package com.meridian.bank.transfer.service;

import com.meridian.bank.admin.entity.AuditOutcome;
import com.meridian.bank.admin.service.AuditService;
import com.meridian.bank.auth.service.SecurityPinService;
import com.meridian.bank.common.exception.BankException;
import com.meridian.bank.common.exception.ErrorCode;
import com.meridian.bank.common.util.MoneyUtil;
import com.meridian.bank.transfer.dto.CreateTransferRequest;
import com.meridian.bank.transfer.dto.ScheduledTransferDtos.CreateScheduledTransferRequest;
import com.meridian.bank.transfer.dto.ScheduledTransferDtos.ScheduledTransferResponse;
import com.meridian.bank.transfer.dto.TransferResponse;
import com.meridian.bank.transfer.entity.ScheduledTransfer;
import com.meridian.bank.transfer.entity.ScheduledTransferStatus;
import com.meridian.bank.transfer.repository.ScheduledTransferRepository;
import com.meridian.bank.transfer.service.ScheduledTransferTxHelper.DueLease;
import com.meridian.bank.transfer.service.ScheduledTransferTxHelper.FailureOutcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

@Service
public class ScheduledTransferService {

    private static final Logger log = LoggerFactory.getLogger(ScheduledTransferService.class);

    private final ScheduledTransferRepository scheduledTransferRepository;
    private final ScheduledTransferTxHelper txHelper;
    private final SecurityPinService securityPinService;
    private final TransferService transferService;
    private final AuditService auditService;
    private final JavaMailSender mailSender;
    private final String fromAddress;

    public ScheduledTransferService(
            ScheduledTransferRepository scheduledTransferRepository,
            ScheduledTransferTxHelper txHelper,
            SecurityPinService securityPinService,
            TransferService transferService,
            AuditService auditService,
            JavaMailSender mailSender,
            @Value("${app.mail.from:no-reply@meridianbank.example.com}") String fromAddress) {
        this.scheduledTransferRepository = scheduledTransferRepository;
        this.txHelper = txHelper;
        this.securityPinService = securityPinService;
        this.transferService = transferService;
        this.auditService = auditService;
        this.mailSender = mailSender;
        this.fromAddress = fromAddress;
    }

    public ScheduledTransferResponse create(
            Long userId,
            CreateScheduledTransferRequest request,
            String clientIp) {
        securityPinService.verifyPin(userId, request.pin(), clientIp);
        ScheduledTransferResponse created = txHelper.createInternal(userId, request);
        auditService.record(
                userId,
                "SCHEDULED_TRANSFER_CREATED",
                "SCHEDULED_TRANSFER",
                created.publicId(),
                clientIp,
                AuditOutcome.SUCCESS,
                "Created " + request.frequency() + " standing instruction of ₹" + created.amount(),
                "nextRunAt=" + created.nextRunAt()
        );
        return created;
    }

    @Transactional(readOnly = true)
    public Page<ScheduledTransferResponse> listMine(Long userId, int page, int size) {
        return scheduledTransferRepository
                .findByUserIdOrderByCreatedAtDesc(userId, PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 50)))
                .map(txHelper::toResponse);
    }

    @Transactional
    public ScheduledTransferResponse pause(Long userId, String publicId, String clientIp) {
        ScheduledTransfer st = requireOwned(userId, publicId);
        if (st.getStatus() != ScheduledTransferStatus.ACTIVE) {
            throw new BankException(
                    HttpStatus.CONFLICT,
                    ErrorCode.CONFLICT,
                    "Only ACTIVE standing instructions can be paused."
            );
        }
        st.pause();
        scheduledTransferRepository.save(st);
        auditService.record(
                userId,
                "SCHEDULED_TRANSFER_PAUSED",
                "SCHEDULED_TRANSFER",
                st.getPublicId(),
                clientIp,
                AuditOutcome.SUCCESS,
                "Customer paused standing instruction",
                null
        );
        return txHelper.toResponse(st);
    }

    @Transactional
    public ScheduledTransferResponse resume(Long userId, String publicId, String clientIp) {
        ScheduledTransfer st = requireOwned(userId, publicId);
        if (st.getStatus() != ScheduledTransferStatus.PAUSED) {
            throw new BankException(
                    HttpStatus.CONFLICT,
                    ErrorCode.CONFLICT,
                    "Only PAUSED standing instructions can be resumed."
            );
        }
        Instant nextRun = st.getNextRunAt().isBefore(Instant.now())
                ? Instant.now().plus(1, ChronoUnit.MINUTES)
                : st.getNextRunAt();
        st.resume(nextRun);
        scheduledTransferRepository.save(st);
        auditService.record(
                userId,
                "SCHEDULED_TRANSFER_RESUMED",
                "SCHEDULED_TRANSFER",
                st.getPublicId(),
                clientIp,
                AuditOutcome.SUCCESS,
                "Customer resumed standing instruction",
                null
        );
        return txHelper.toResponse(st);
    }

    @Transactional
    public ScheduledTransferResponse cancel(Long userId, String publicId, String clientIp) {
        ScheduledTransfer st = requireOwned(userId, publicId);
        if (st.getStatus() == ScheduledTransferStatus.COMPLETED || st.getStatus() == ScheduledTransferStatus.CANCELLED) {
            throw new BankException(
                    HttpStatus.CONFLICT,
                    ErrorCode.CONFLICT,
                    "Standing instruction is already " + st.getStatus() + "."
            );
        }
        st.cancel();
        scheduledTransferRepository.save(st);
        auditService.record(
                userId,
                "SCHEDULED_TRANSFER_CANCELLED",
                "SCHEDULED_TRANSFER",
                st.getPublicId(),
                clientIp,
                AuditOutcome.SUCCESS,
                "Customer cancelled standing instruction",
                null
        );
        return txHelper.toResponse(st);
    }

    // Claims due IDs via FOR UPDATE SKIP LOCKED + lease through TxHelper proxy,
    // then delegates each transfer to TransferService without holding locks across REQUIRES_NEW operations.
    public int processDueTransfers() {
        List<DueLease> claimed = txHelper.claimDueTransfers(Instant.now());
        int processed = 0;
        for (DueLease lease : claimed) {
            processClaimedTransfer(lease);
            processed++;
        }
        return processed;
    }

    private void processClaimedTransfer(DueLease lease) {
        String idempotencyKey = UUID.nameUUIDFromBytes(
                ("sched:" + lease.publicId() + ":" + lease.scheduledSlot() + ":try-" + lease.retryAttempt())
                        .getBytes(StandardCharsets.UTF_8)
        ).toString();

        CreateTransferRequest transferReq = new CreateTransferRequest(
                lease.fromAccountPublicId(),
                lease.beneficiaryPublicId(),
                null,
                MoneyUtil.format(lease.amount()),
                lease.description(),
                lease.category(),
                "0000"
        );

        try {
            TransferResponse response = transferService.executePreAuthorizedTransfer(
                    lease.userId(),
                    idempotencyKey,
                    transferReq,
                    "SCHEDULER"
            );
            txHelper.recordExecutionSuccess(
                    lease.id(),
                    response.reference(),
                    lease.scheduledSlot(),
                    lease.frequency(),
                    lease.endDate()
            );
        } catch (Exception ex) {
            log.warn("Scheduled transfer {} execution attempt {} failed: {}",
                    lease.publicId(), lease.retryAttempt() + 1, ex.getMessage());
            FailureOutcome outcome = txHelper.recordExecutionFailure(lease.id(), ex.getMessage());
            if (outcome.permanentlyFailed()) {
                sendFailureEmail(outcome.recipientEmail(), outcome.title(), outcome.body());
            }
        }
    }

    private void sendFailureEmail(String recipient, String subject, String body) {
        try {
            SimpleMailMessage msg = new SimpleMailMessage();
            msg.setFrom(fromAddress);
            msg.setTo(recipient);
            msg.setSubject("NFP: " + subject);
            msg.setText(body + "\n\nSign in to NFP to review your account or standing instructions.\n");
            mailSender.send(msg);
        } catch (MailException ex) {
            log.warn("Failed to send scheduled transfer failure notice to {}: {}", recipient, ex.getMessage());
        }
    }

    private ScheduledTransfer requireOwned(Long userId, String publicId) {
        return scheduledTransferRepository.findByPublicIdAndUserId(publicId.trim(), userId)
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Scheduled transfer not found."
                ));
    }
}
