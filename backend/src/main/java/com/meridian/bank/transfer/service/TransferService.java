package com.meridian.bank.transfer.service;

import com.meridian.bank.account.entity.Account;
import com.meridian.bank.admin.entity.AuditOutcome;
import com.meridian.bank.admin.service.AuditService;
import com.meridian.bank.auth.entity.CustomerProfile;
import com.meridian.bank.auth.repository.CustomerProfileRepository;
import com.meridian.bank.auth.service.SecurityPinService;
import com.meridian.bank.common.exception.BankException;
import com.meridian.bank.common.exception.ErrorCode;
import com.meridian.bank.common.util.MaskingUtil;
import com.meridian.bank.common.util.MoneyUtil;
import com.meridian.bank.fraud.service.FraudDetectionService;
import com.meridian.bank.transaction.entity.LedgerEntry;
import com.meridian.bank.transaction.entity.LedgerEntryType;
import com.meridian.bank.transaction.entity.Transaction;
import com.meridian.bank.transaction.entity.TransactionType;
import com.meridian.bank.transaction.repository.LedgerEntryRepository;
import com.meridian.bank.transaction.repository.TransactionRepository;
import com.meridian.bank.transaction.service.LedgerPostingService;
import com.meridian.bank.transfer.dto.CreateTransferRequest;
import com.meridian.bank.transfer.dto.TransferLimitsResponse;
import com.meridian.bank.transfer.dto.TransferResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class TransferService {

    private final TransferTxProcessor txProcessor;
    private final IdempotencyService idempotencyService;
    private final SecurityPinService securityPinService;
    private final LedgerPostingService ledgerPostingService;
    private final FraudDetectionService fraudDetectionService;
    private final AuditService auditService;
    private final TransferLimitService transferLimitService;
    private final TransactionRepository transactionRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final CustomerProfileRepository profileRepository;

    public TransferService(
            TransferTxProcessor txProcessor,
            IdempotencyService idempotencyService,
            SecurityPinService securityPinService,
            LedgerPostingService ledgerPostingService,
            FraudDetectionService fraudDetectionService,
            AuditService auditService,
            TransferLimitService transferLimitService,
            TransactionRepository transactionRepository,
            LedgerEntryRepository ledgerEntryRepository,
            CustomerProfileRepository profileRepository) {
        this.txProcessor = txProcessor;
        this.idempotencyService = idempotencyService;
        this.securityPinService = securityPinService;
        this.ledgerPostingService = ledgerPostingService;
        this.fraudDetectionService = fraudDetectionService;
        this.auditService = auditService;
        this.transferLimitService = transferLimitService;
        this.transactionRepository = transactionRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.profileRepository = profileRepository;
    }

    // Coordinates Step 1 (idempotency), Step 2 (PIN), Step 3-6 (single-connection TX), and Step 7 (post-rollback failure audit)
    // so REQUIRES_NEW operations never open a second DB connection while account locks are held.
    public TransferResponse transfer(
            Long userId,
            String idempotencyKey,
            CreateTransferRequest request,
            String clientIp) {
        return executeTransferCore(userId, idempotencyKey, request, clientIp, true, "TRANSFER");
    }

    // Reuses the exact same locking, balance, limit, ledger, idempotency, and audit path
    // for PIN-preauthorized standing instructions triggered by the scheduler.
    public TransferResponse executePreAuthorizedTransfer(
            Long userId,
            String idempotencyKey,
            CreateTransferRequest request,
            String clientIp) {
        return executeTransferCore(userId, idempotencyKey, request, clientIp, false, "SCHEDULED_TRANSFER");
    }

    private TransferResponse executeTransferCore(
            Long userId,
            String idempotencyKey,
            CreateTransferRequest request,
            String clientIp,
            boolean verifyPin,
            String auditActionPrefix) {
        idempotencyService.validateKeyFormat(idempotencyKey);
        String beneficiaryId = request.beneficiaryPublicId() != null ? request.beneficiaryPublicId().trim() : "";
        String directAccountNumber = request.toAccountNumber() != null ? request.toAccountNumber().trim() : "";
        if (beneficiaryId.isEmpty() && directAccountNumber.isEmpty()) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.VALIDATION_ERROR,
                    "Select a beneficiary or destination account number."
            );
        }

        String cleanDescription = (request.description() != null && !request.description().isBlank())
                ? request.description().trim()
                : "Internal funds transfer";
        String cleanCategory = (request.category() != null && !request.category().isBlank())
                ? request.category().trim()
                : "Transfer";

        BigDecimal amount = MoneyUtil.parsePositiveAmount(request.amount());
        String requestHash = idempotencyService.hashRequest(
                request.fromAccountPublicId().trim()
                        + "|" + beneficiaryId
                        + "|" + directAccountNumber
                        + "|" + MoneyUtil.format(amount)
                        + "|" + cleanDescription
                        + "|" + cleanCategory
        );

        // Step 1: Idempotency replay short-circuit (before PIN check or locking).
        Optional<TransferResponse> cached = idempotencyService.findCachedResponse(
                userId,
                idempotencyKey,
                requestHash,
                TransferResponse.class
        );
        if (cached.isPresent()) {
            return cached.get();
        }

        if (verifyPin) {
            // Step 2: Verify transaction PIN in its own short transaction.
            securityPinService.verifyPin(userId, request.pin(), clientIp);
        }

        try {
            TransferResponse response = txProcessor.execute(
                    userId,
                    idempotencyKey,
                    requestHash,
                    request,
                    amount,
                    cleanDescription,
                    cleanCategory
            );
            auditService.record(
                    userId,
                    auditActionPrefix + "_COMPLETED",
                    "TRANSACTION",
                    response.reference(),
                    clientIp,
                    AuditOutcome.SUCCESS,
                    "Transferred ₹" + response.amount() + " to " + response.toAccountMasked(),
                    null
            );
            return response;
        } catch (TransferTxProcessor.FailedTransferException ex) {
            BankException bankEx = ex.getCauseException();
            ledgerPostingService.recordFailedAttempt(
                    ex.getFromAccountId(),
                    ex.getToAccountId(),
                    userId,
                    TransactionType.INTERNAL_TRANSFER,
                    ex.getAmount(),
                    ex.getDescription(),
                    bankEx.getErrorCode().name(),
                    bankEx.getMessage()
            );
            if (ex.getFraudRulesSummary() != null) {
                fraudDetectionService.recordBlockedAlert(
                        ex.getFromAccountId(),
                        ex.getFraudRulesSummary(),
                        ex.getFraudRiskScore()
                );
            }
            auditService.record(
                    userId,
                    auditActionPrefix + "_FAILED",
                    "TRANSACTION",
                    request.fromAccountPublicId(),
                    clientIp,
                    AuditOutcome.FAILURE,
                    bankEx.getErrorCode().name() + ": " + bankEx.getMessage(),
                    null
            );
            throw bankEx;
        }
    }

    @Transactional(readOnly = true)
    public TransferLimitsResponse getLimits(Long userId) {
        return transferLimitService.getLimitsSummary(userId);
    }

    @Transactional(readOnly = true)
    public Page<TransferResponse> getHistory(Long userId, Pageable pageable) {
        Page<Transaction> page = transactionRepository.findTransferHistoryForUser(userId, pageable);
        List<Transaction> txs = page.getContent();
        if (txs.isEmpty()) {
            return page.map(tx -> null);
        }

        List<Long> txIds = txs.stream().map(Transaction::getId).toList();
        Map<Long, List<LedgerEntry>> entriesByTx = ledgerEntryRepository.findByTransactionIdIn(txIds)
                .stream()
                .collect(Collectors.groupingBy(e -> e.getTransaction().getId()));

        Set<Long> recipientUserIds = txs.stream()
                .map(tx -> tx.getToAccount().getUser())
                .filter(Objects::nonNull)
                .map(u -> u.getId())
                .collect(Collectors.toSet());
        Map<Long, String> nameByUserId = recipientUserIds.isEmpty()
                ? Map.of()
                : profileRepository.findByUserIdIn(recipientUserIds)
                        .stream()
                        .collect(Collectors.toMap(
                                p -> p.getUser().getId(),
                                p -> (p.getFirstName() + " " + p.getLastName()).trim()
                        ));

        return page.map(tx -> toHistoryResponse(userId, tx, entriesByTx.getOrDefault(tx.getId(), List.of()), nameByUserId));
    }

    private TransferResponse toHistoryResponse(
            Long userId,
            Transaction tx,
            List<LedgerEntry> entries,
            Map<Long, String> nameByUserId) {
        Account from = tx.getFromAccount();
        Account to = tx.getToAccount();
        boolean isDebit = from.getUser() != null && from.getUser().getId().equals(userId);
        LedgerEntryType expectedEntryType = isDebit ? LedgerEntryType.DEBIT : LedgerEntryType.CREDIT;
        String balanceAfter = entries.stream()
                .filter(e -> e.getEntryType() == expectedEntryType)
                .findFirst()
                .map(e -> MoneyUtil.format(e.getBalanceAfter()))
                .orElse(null);

        String recipientName = (to.getUser() != null)
                ? nameByUserId.getOrDefault(to.getUser().getId(), "NFP Customer")
                : "NFP Account";

        return new TransferResponse(
                tx.getPublicId(),
                tx.getReference(),
                tx.getTransactionType(),
                tx.getStatus(),
                isDebit ? "DEBIT" : "CREDIT",
                MoneyUtil.format(tx.getAmount()),
                from.getPublicId(),
                MaskingUtil.maskAccountNumber(from.getAccountNumber()),
                MaskingUtil.maskAccountNumber(to.getAccountNumber()),
                recipientName,
                tx.getDescription(),
                tx.getCategory(),
                balanceAfter,
                tx.getCompletedAt() != null ? tx.getCompletedAt().toString() : null,
                tx.getCreatedAt().toString()
        );
    }
}
