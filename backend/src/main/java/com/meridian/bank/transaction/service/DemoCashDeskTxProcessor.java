package com.meridian.bank.transaction.service;

import com.meridian.bank.account.entity.Account;
import com.meridian.bank.account.entity.AccountStatus;
import com.meridian.bank.account.entity.SystemAccountCode;
import com.meridian.bank.account.repository.AccountRepository;
import com.meridian.bank.admin.entity.AuditOutcome;
import com.meridian.bank.admin.service.AuditService;
import com.meridian.bank.auth.entity.CustomerProfile;
import com.meridian.bank.auth.entity.User;
import com.meridian.bank.auth.repository.CustomerProfileRepository;
import com.meridian.bank.auth.repository.UserRepository;
import com.meridian.bank.common.exception.BankException;
import com.meridian.bank.common.exception.ErrorCode;
import com.meridian.bank.common.util.MoneyUtil;
import com.meridian.bank.transaction.dto.CashDeskRequest;
import com.meridian.bank.transaction.dto.TransactionSummaryResponse;
import com.meridian.bank.transaction.entity.Transaction;
import com.meridian.bank.transaction.entity.TransactionType;
import com.meridian.bank.transaction.event.TransactionCompletedEvent;
import com.meridian.bank.transfer.service.IdempotencyService;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

@Component
public class DemoCashDeskTxProcessor {

    private static final BigDecimal MAX_SINGLE_OPERATION = new BigDecimal("100000.00");

    private final AccountRepository accountRepository;
    private final UserRepository userRepository;
    private final CustomerProfileRepository profileRepository;
    private final IdempotencyService idempotencyService;
    private final LedgerPostingService ledgerPostingService;
    private final AuditService auditService;
    private final ApplicationEventPublisher eventPublisher;

    public DemoCashDeskTxProcessor(
            AccountRepository accountRepository,
            UserRepository userRepository,
            CustomerProfileRepository profileRepository,
            IdempotencyService idempotencyService,
            LedgerPostingService ledgerPostingService,
            AuditService auditService,
            ApplicationEventPublisher eventPublisher) {
        this.accountRepository = accountRepository;
        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
        this.idempotencyService = idempotencyService;
        this.ledgerPostingService = ledgerPostingService;
        this.auditService = auditService;
        this.eventPublisher = eventPublisher;
    }

    public static class FailedTxContextException extends RuntimeException {
        private final BankException causeException;
        private final Long fromAccountId;
        private final Long toAccountId;
        private final BigDecimal amount;
        private final String description;

        public FailedTxContextException(
                BankException causeException,
                Long fromAccountId,
                Long toAccountId,
                BigDecimal amount,
                String description) {
            super(causeException.getMessage(), causeException);
            this.causeException = causeException;
            this.fromAccountId = fromAccountId;
            this.toAccountId = toAccountId;
            this.amount = amount;
            this.description = description;
        }

        public BankException getCauseException() {
            return causeException;
        }

        public Long getFromAccountId() {
            return fromAccountId;
        }

        public Long getToAccountId() {
            return toAccountId;
        }

        public BigDecimal getAmount() {
            return amount;
        }

        public String getDescription() {
            return description;
        }
    }

    @Transactional
    public TransactionSummaryResponse execute(
            Long userId,
            String idempotencyKey,
            CashDeskRequest request,
            TransactionType type,
            String clientIp) {
        idempotencyService.validateKeyFormat(idempotencyKey);
        String requestHash = idempotencyService.hashRequest(
                type.name() + "|" + request.accountPublicId() + "|" + request.amount()
        );
        Optional<TransactionSummaryResponse> cached = idempotencyService.findCachedResponse(
                userId,
                idempotencyKey,
                requestHash,
                TransactionSummaryResponse.class
        );
        if (cached.isPresent()) {
            return cached.get();
        }

        BigDecimal amount = MoneyUtil.parsePositiveAmount(request.amount());
        if (amount.compareTo(MAX_SINGLE_OPERATION) > 0) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.INVALID_AMOUNT,
                    "Single Demo Cash Desk operation cannot exceed ₹1,00,000.00."
            );
        }

        User customer = userRepository.findById(userId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "User not found."));

        Long customerAccountId = accountRepository.findIdByPublicIdAndUserId(request.accountPublicId(), userId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Account not found."));

        Long cashSettlementId = accountRepository.findIdBySystemAccountCode(SystemAccountCode.CASH_SETTLEMENT)
                .orElseThrow(() -> new IllegalStateException("CASH_SETTLEMENT system account missing"));

        // Lock both accounts via primary-key point lookups in strict ascending ID order.
        long firstLockId = Math.min(customerAccountId, cashSettlementId);
        long secondLockId = Math.max(customerAccountId, cashSettlementId);
        Account firstLocked = accountRepository.findByIdForUpdate(firstLockId).orElseThrow();
        Account secondLocked = accountRepository.findByIdForUpdate(secondLockId).orElseThrow();
        Account customerAccount = firstLocked.getId().equals(customerAccountId) ? firstLocked : secondLocked;
        Account cashSettlement = firstLocked.getId().equals(cashSettlementId) ? firstLocked : secondLocked;

        String cleanDescription = (request.description() != null && !request.description().isBlank())
                ? request.description().trim()
                : (type == TransactionType.DEPOSIT ? "Demo cash desk deposit" : "Demo cash desk withdrawal");
        String cleanCategory = (request.category() != null && !request.category().isBlank())
                ? request.category().trim()
                : "Cash Desk";

        Long fromId = type == TransactionType.DEPOSIT ? cashSettlement.getId() : customerAccount.getId();
        Long toId = type == TransactionType.DEPOSIT ? customerAccount.getId() : cashSettlement.getId();

        if (customerAccount.getStatus() != AccountStatus.ACTIVE) {
            throw new FailedTxContextException(
                    new BankException(
                            HttpStatus.BAD_REQUEST,
                            ErrorCode.ILLEGAL_ACCOUNT_STATE,
                            "Account must be ACTIVE for Demo Cash Desk transactions."
                    ),
                    fromId,
                    toId,
                    amount,
                    cleanDescription
            );
        }

        if (type == TransactionType.WITHDRAWAL) {
            BigDecimal remaining = customerAccount.getBalance().subtract(amount);
            if (remaining.compareTo(BigDecimal.ZERO) < 0) {
                throw new FailedTxContextException(
                        new BankException(
                                HttpStatus.BAD_REQUEST,
                                ErrorCode.INSUFFICIENT_FUNDS,
                                "Insufficient funds for this withdrawal."
                        ),
                        fromId,
                        toId,
                        amount,
                        cleanDescription
                );
            }
            if (remaining.compareTo(customerAccount.getMinimumBalance()) < 0) {
                throw new FailedTxContextException(
                        new BankException(
                                HttpStatus.BAD_REQUEST,
                                ErrorCode.MINIMUM_BALANCE_BREACH,
                                "Withdrawal would bring balance below the minimum balance of ₹"
                                        + MoneyUtil.format(customerAccount.getMinimumBalance()) + "."
                        ),
                        fromId,
                        toId,
                        amount,
                        cleanDescription
                );
            }
        }

        Account debitAccount = type == TransactionType.DEPOSIT ? cashSettlement : customerAccount;
        Account creditAccount = type == TransactionType.DEPOSIT ? customerAccount : cashSettlement;

        Transaction tx = ledgerPostingService.postBalancedMovement(
                debitAccount,
                creditAccount,
                customer,
                type,
                amount,
                cleanDescription,
                cleanCategory
        );

        String direction = type == TransactionType.DEPOSIT ? "CREDIT" : "DEBIT";
        String balanceAfter = MoneyUtil.format(customerAccount.getBalance());
        TransactionSummaryResponse response = new TransactionSummaryResponse(
                tx.getPublicId(),
                tx.getReference(),
                tx.getTransactionType(),
                tx.getStatus(),
                direction,
                MoneyUtil.format(amount),
                balanceAfter,
                tx.getDescription(),
                tx.getCategory(),
                "Demo Cash Desk",
                tx.getCompletedAt() != null ? tx.getCompletedAt().toString() : null,
                tx.getCreatedAt().toString()
        );

        idempotencyService.storeResponse(customer, idempotencyKey, requestHash, HttpStatus.CREATED.value(), response);
        auditService.record(
                userId,
                type == TransactionType.DEPOSIT ? "DEMO_CASH_DEPOSIT" : "DEMO_CASH_WITHDRAWAL",
                "TRANSACTION",
                tx.getReference(),
                clientIp,
                AuditOutcome.SUCCESS,
                cleanDescription,
                null
        );

        String firstName = profileRepository.findByUserId(userId)
                .map(CustomerProfile::getFirstName)
                .orElse("Customer");
        eventPublisher.publishEvent(new TransactionCompletedEvent(
                userId,
                customer.getEmail(),
                firstName,
                tx.getReference(),
                type,
                direction,
                MoneyUtil.format(amount),
                balanceAfter,
                cleanDescription
        ));

        return response;
    }
}
