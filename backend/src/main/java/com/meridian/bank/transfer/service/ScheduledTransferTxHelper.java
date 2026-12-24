package com.meridian.bank.transfer.service;

import com.meridian.bank.account.entity.Account;
import com.meridian.bank.account.entity.AccountStatus;
import com.meridian.bank.account.repository.AccountRepository;
import com.meridian.bank.auth.entity.User;
import com.meridian.bank.auth.repository.UserRepository;
import com.meridian.bank.beneficiary.entity.Beneficiary;
import com.meridian.bank.beneficiary.service.BeneficiaryService;
import com.meridian.bank.common.exception.BankException;
import com.meridian.bank.common.exception.ErrorCode;
import com.meridian.bank.common.util.MaskingUtil;
import com.meridian.bank.common.util.MoneyUtil;
import com.meridian.bank.notification.entity.Notification;
import com.meridian.bank.notification.repository.NotificationRepository;
import com.meridian.bank.transfer.dto.ScheduledTransferDtos.CreateScheduledTransferRequest;
import com.meridian.bank.transfer.dto.ScheduledTransferDtos.ScheduledTransferResponse;
import com.meridian.bank.transfer.entity.ScheduledFrequency;
import com.meridian.bank.transfer.entity.ScheduledTransfer;
import com.meridian.bank.transfer.entity.ScheduledTransferStatus;
import com.meridian.bank.transfer.repository.ScheduledTransferRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;

@Component
public class ScheduledTransferTxHelper {

    public static final int MAX_RETRIES = 3;
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final ScheduledTransferRepository scheduledTransferRepository;
    private final AccountRepository accountRepository;
    private final UserRepository userRepository;
    private final BeneficiaryService beneficiaryService;
    private final NotificationRepository notificationRepository;

    public ScheduledTransferTxHelper(
            ScheduledTransferRepository scheduledTransferRepository,
            AccountRepository accountRepository,
            UserRepository userRepository,
            BeneficiaryService beneficiaryService,
            NotificationRepository notificationRepository) {
        this.scheduledTransferRepository = scheduledTransferRepository;
        this.accountRepository = accountRepository;
        this.userRepository = userRepository;
        this.beneficiaryService = beneficiaryService;
        this.notificationRepository = notificationRepository;
    }

    public record DueLease(
            Long id,
            String publicId,
            Long userId,
            String fromAccountPublicId,
            String beneficiaryPublicId,
            String beneficiaryName,
            BigDecimal amount,
            ScheduledFrequency frequency,
            String description,
            String category,
            Instant scheduledSlot,
            int retryAttempt,
            LocalDate endDate
    ) {
    }

    public record FailureOutcome(
            boolean permanentlyFailed,
            String recipientEmail,
            String title,
            String body
    ) {
    }

    @Transactional
    public ScheduledTransferResponse createInternal(Long userId, CreateScheduledTransferRequest request) {
        BigDecimal amount = MoneyUtil.parsePositiveAmount(request.amount());
        Instant now = Instant.now();
        if (request.nextRunAt().isBefore(now.minus(5, ChronoUnit.MINUTES))) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.VALIDATION_ERROR,
                    "Scheduled run time must be in the future."
            );
        }
        if (request.endDate() != null) {
            LocalDate firstIstDate = request.nextRunAt().atZone(IST).toLocalDate();
            if (request.endDate().isBefore(firstIstDate)) {
                throw new BankException(
                        HttpStatus.BAD_REQUEST,
                        ErrorCode.VALIDATION_ERROR,
                        "End date cannot be earlier than the first scheduled run date."
                );
            }
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "User not found."));

        Account fromAccount = accountRepository.findByPublicIdAndUserId(request.fromAccountPublicId().trim(), userId)
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Source account not found."
                ));
        if (fromAccount.getStatus() != AccountStatus.ACTIVE) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.ILLEGAL_ACCOUNT_STATE,
                    "Source account must be ACTIVE to schedule transfers."
            );
        }

        Beneficiary beneficiary = beneficiaryService.requireActiveBeneficiaryForTransfer(userId, request.beneficiaryPublicId().trim());

        String cleanDesc = request.description() != null && !request.description().isBlank()
                ? request.description().trim()
                : "Scheduled transfer to " + beneficiary.getBeneficiaryName();
        String cleanCat = request.category() != null && !request.category().isBlank()
                ? request.category().trim()
                : "Scheduled";

        ScheduledTransfer entity = new ScheduledTransfer(
                user,
                fromAccount,
                beneficiary,
                amount,
                request.frequency(),
                cleanDesc,
                cleanCat,
                request.nextRunAt(),
                request.endDate()
        );
        entity = scheduledTransferRepository.save(entity);
        return toResponse(entity);
    }

    @Transactional
    public List<DueLease> claimDueTransfers(Instant now) {
        List<Long> ids = scheduledTransferRepository.findDueIdsForUpdateSkipLocked(now);
        Instant leaseUntil = now.plus(5, ChronoUnit.MINUTES);
        return ids.stream()
                .map(id -> {
                    ScheduledTransfer st = scheduledTransferRepository.findDetailedById(id).orElse(null);
                    if (st == null || st.getStatus() != ScheduledTransferStatus.ACTIVE) {
                        return null;
                    }
                    Instant scheduledSlot = st.getNextRunAt();
                    int retryAttempt = st.getRetryCount();
                    st.claimLeaseUntil(leaseUntil);
                    scheduledTransferRepository.save(st);
                    return new DueLease(
                            st.getId(),
                            st.getPublicId(),
                            st.getUser().getId(),
                            st.getFromAccount().getPublicId(),
                            st.getBeneficiary().getPublicId(),
                            st.getBeneficiary().getBeneficiaryName(),
                            st.getAmount(),
                            st.getFrequency(),
                            st.getDescription(),
                            st.getCategory(),
                            scheduledSlot,
                            retryAttempt,
                            st.getEndDate()
                    );
                })
                .filter(Objects::nonNull)
                .toList();
    }

    @Transactional
    public void recordExecutionSuccess(
            Long id,
            String txReference,
            Instant executedSlot,
            ScheduledFrequency frequency,
            LocalDate endDate) {
        ScheduledTransfer st = scheduledTransferRepository.findDetailedById(id).orElseThrow();
        Instant now = Instant.now();
        Instant nextRun = computeNextRun(executedSlot, frequency, endDate);
        st.recordSuccess(now, txReference, nextRun);
        scheduledTransferRepository.save(st);
    }

    @Transactional
    public FailureOutcome recordExecutionFailure(Long id, String reason) {
        ScheduledTransfer st = scheduledTransferRepository.findDetailedById(id).orElseThrow();
        Instant now = Instant.now();
        int nextRetryCount = st.getRetryCount() + 1;
        if (nextRetryCount < MAX_RETRIES) {
            st.recordFailureAndRetry(now, reason, now.plus(15, ChronoUnit.MINUTES));
            scheduledTransferRepository.save(st);
            return new FailureOutcome(false, st.getUser().getEmail(), null, null);
        }

        st.markFailed(now, reason);
        scheduledTransferRepository.save(st);

        String title = "Scheduled transfer failed after 3 attempts";
        String body = String.format(
                "Your scheduled transfer of ₹%s to %s failed after %d attempts (%s) and has been stopped.",
                MoneyUtil.format(st.getAmount()),
                st.getBeneficiary().getBeneficiaryName(),
                MAX_RETRIES,
                reason
        );
        notificationRepository.save(new Notification(st.getUser(), "SCHEDULED_TRANSFER_FAILED", title, body));
        return new FailureOutcome(true, st.getUser().getEmail(), title, body);
    }

    public ScheduledTransferResponse toResponse(ScheduledTransfer st) {
        return new ScheduledTransferResponse(
                st.getPublicId(),
                st.getFromAccount().getPublicId(),
                MaskingUtil.maskAccountNumber(st.getFromAccount().getAccountNumber()),
                st.getBeneficiary().getPublicId(),
                st.getBeneficiary().getBeneficiaryName(),
                MaskingUtil.maskAccountNumber(st.getBeneficiary().getAccountNumber()),
                MoneyUtil.format(st.getAmount()),
                st.getFrequency(),
                st.getStatus(),
                st.getDescription(),
                st.getCategory(),
                st.getNextRunAt().toString(),
                st.getLastRunAt() != null ? st.getLastRunAt().toString() : null,
                st.getLastTransactionReference(),
                st.getRetryCount(),
                st.getLastError(),
                st.getEndDate() != null ? st.getEndDate().toString() : null,
                st.getCreatedAt().toString()
        );
    }

    private Instant computeNextRun(Instant currentSlot, ScheduledFrequency frequency, LocalDate endDate) {
        if (frequency == ScheduledFrequency.ONE_TIME) {
            return null;
        }
        ZonedDateTime zdt = currentSlot.atZone(IST);
        ZonedDateTime nextZdt = frequency == ScheduledFrequency.WEEKLY
                ? zdt.plusWeeks(1)
                : zdt.plusMonths(1);
        if (endDate != null && nextZdt.toLocalDate().isAfter(endDate)) {
            return null;
        }
        return nextZdt.toInstant();
    }
}
