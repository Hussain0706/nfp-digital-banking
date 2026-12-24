package com.meridian.bank.transfer.service;

import com.meridian.bank.account.entity.Account;
import com.meridian.bank.account.entity.AccountStatus;
import com.meridian.bank.account.entity.AccountType;
import com.meridian.bank.account.repository.AccountRepository;
import com.meridian.bank.admin.repository.SystemSettingRepository;
import com.meridian.bank.auth.entity.CustomerProfile;
import com.meridian.bank.auth.entity.User;
import com.meridian.bank.auth.repository.CustomerProfileRepository;
import com.meridian.bank.auth.repository.UserRepository;
import com.meridian.bank.beneficiary.entity.Beneficiary;
import com.meridian.bank.beneficiary.service.BeneficiaryService;
import com.meridian.bank.common.exception.BankException;
import com.meridian.bank.common.exception.ErrorCode;
import com.meridian.bank.common.util.MaskingUtil;
import com.meridian.bank.common.util.MoneyUtil;
import com.meridian.bank.fraud.service.FraudDetectionService;
import com.meridian.bank.fraud.service.FraudDetectionService.FraudEvaluation;
import com.meridian.bank.transaction.entity.Transaction;
import com.meridian.bank.transaction.entity.TransactionType;
import com.meridian.bank.transaction.event.TransactionCompletedEvent;
import com.meridian.bank.transaction.service.LedgerPostingService;
import com.meridian.bank.transfer.dto.CreateTransferRequest;
import com.meridian.bank.transfer.dto.TransferResponse;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

@Component
public class TransferTxProcessor {

    private final AccountRepository accountRepository;
    private final UserRepository userRepository;
    private final CustomerProfileRepository profileRepository;
    private final SystemSettingRepository settingRepository;
    private final IdempotencyService idempotencyService;
    private final BeneficiaryService beneficiaryService;
    private final TransferLimitService transferLimitService;
    private final LedgerPostingService ledgerPostingService;
    private final FraudDetectionService fraudDetectionService;
    private final ApplicationEventPublisher eventPublisher;

    public TransferTxProcessor(
            AccountRepository accountRepository,
            UserRepository userRepository,
            CustomerProfileRepository profileRepository,
            SystemSettingRepository settingRepository,
            IdempotencyService idempotencyService,
            BeneficiaryService beneficiaryService,
            TransferLimitService transferLimitService,
            LedgerPostingService ledgerPostingService,
            FraudDetectionService fraudDetectionService,
            ApplicationEventPublisher eventPublisher) {
        this.accountRepository = accountRepository;
        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
        this.settingRepository = settingRepository;
        this.idempotencyService = idempotencyService;
        this.beneficiaryService = beneficiaryService;
        this.transferLimitService = transferLimitService;
        this.ledgerPostingService = ledgerPostingService;
        this.fraudDetectionService = fraudDetectionService;
        this.eventPublisher = eventPublisher;
    }

    public static class FailedTransferException extends RuntimeException {
        private final BankException causeException;
        private final Long fromAccountId;
        private final Long toAccountId;
        private final BigDecimal amount;
        private final String description;
        private final String fraudRulesSummary;
        private final int fraudRiskScore;

        public FailedTransferException(
                BankException causeException,
                Long fromAccountId,
                Long toAccountId,
                BigDecimal amount,
                String description) {
            this(causeException, fromAccountId, toAccountId, amount, description, null, 0);
        }

        public FailedTransferException(
                BankException causeException,
                Long fromAccountId,
                Long toAccountId,
                BigDecimal amount,
                String description,
                String fraudRulesSummary,
                int fraudRiskScore) {
            super(causeException.getMessage(), causeException);
            this.causeException = causeException;
            this.fromAccountId = fromAccountId;
            this.toAccountId = toAccountId;
            this.amount = amount;
            this.description = description;
            this.fraudRulesSummary = fraudRulesSummary;
            this.fraudRiskScore = fraudRiskScore;
        }

        public String getFraudRulesSummary() {
            return fraudRulesSummary;
        }

        public int getFraudRiskScore() {
            return fraudRiskScore;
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
    public TransferResponse execute(
            Long userId,
            String idempotencyKey,
            String requestHash,
            CreateTransferRequest request,
            BigDecimal amount,
            String cleanDescription,
            String cleanCategory) {
        // Re-check idempotency cleanly inside transaction before locking accounts.
        Optional<TransferResponse> cached = idempotencyService.findCachedResponse(
                userId,
                idempotencyKey,
                requestHash,
                TransferResponse.class
        );
        if (cached.isPresent()) {
            return cached.get();
        }

        String beneficiaryId = request.beneficiaryPublicId() != null ? request.beneficiaryPublicId().trim() : "";
        String directAccountNumber = request.toAccountNumber() != null ? request.toAccountNumber().trim() : "";

        User sender = userRepository.findById(userId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "User not found."));

        Long fromAccountId = accountRepository.findIdByPublicIdAndUserId(request.fromAccountPublicId().trim(), userId)
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Source account not found."
                ));

        Beneficiary verifiedBeneficiary = null;
        String targetAccountNumber;
        if (!beneficiaryId.isEmpty()) {
            verifiedBeneficiary = beneficiaryService.requireActiveBeneficiaryForTransfer(userId, beneficiaryId);
            targetAccountNumber = verifiedBeneficiary.getAccountNumber();
        } else {
            targetAccountNumber = directAccountNumber;
        }

        Long toAccountId = accountRepository.findIdByAccountNumber(targetAccountNumber)
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Recipient account not found."
                ));

        if (fromAccountId.equals(toAccountId)) {
            throw new FailedTransferException(
                    new BankException(
                            HttpStatus.BAD_REQUEST,
                            ErrorCode.SAME_ACCOUNT_TRANSFER,
                            "Source and destination accounts must be different."
                    ),
                    fromAccountId,
                    toAccountId,
                    amount,
                    cleanDescription
            );
        }

        // Step 3: Lock both accounts via primary-key point lookups in strict ascending ID order.
        long firstLockId = Math.min(fromAccountId, toAccountId);
        long secondLockId = Math.max(fromAccountId, toAccountId);
        Account firstLocked = accountRepository.findByIdForUpdate(firstLockId).orElseThrow();
        Account secondLocked = accountRepository.findByIdForUpdate(secondLockId).orElseThrow();
        Account fromAccount = firstLocked.getId().equals(fromAccountId) ? firstLocked : secondLocked;
        Account toAccount = firstLocked.getId().equals(toAccountId) ? firstLocked : secondLocked;

        // If caller specified raw account number for another customer's account, enforce beneficiary + cooling period.
        if (verifiedBeneficiary == null
                && (toAccount.getUser() == null || !toAccount.getUser().getId().equals(userId))) {
            try {
                verifiedBeneficiary = beneficiaryService.requireActiveBeneficiaryByAccountNumberForTransfer(
                        userId,
                        targetAccountNumber
                );
            } catch (BankException ex) {
                throw new FailedTransferException(
                        ex,
                        fromAccount.getId(),
                        toAccount.getId(),
                        amount,
                        cleanDescription
                );
            }
        }

        // Step 4: Account state, minimum balance, and limit checks on locked balances.
        validateAccountsForTransfer(fromAccount, toAccount, amount, cleanDescription);
        validateLimitsForTransfer(userId, fromAccount, toAccount, amount, cleanDescription);

        BigDecimal afterDebit = fromAccount.getBalance().subtract(amount);
        if (fromAccount.getBalance().compareTo(amount) < 0) {
            throw new FailedTransferException(
                    new BankException(
                            HttpStatus.BAD_REQUEST,
                            ErrorCode.INSUFFICIENT_FUNDS,
                            "Insufficient funds for this transfer."
                    ),
                    fromAccount.getId(),
                    toAccount.getId(),
                    amount,
                    cleanDescription
            );
        }
        if (afterDebit.compareTo(fromAccount.getMinimumBalance()) < 0) {
            throw new FailedTransferException(
                    new BankException(
                            HttpStatus.BAD_REQUEST,
                            ErrorCode.MINIMUM_BALANCE_BREACH,
                            "Transfer would bring balance below the minimum balance of ₹"
                                    + MoneyUtil.format(fromAccount.getMinimumBalance()) + "."
                    ),
                    fromAccount.getId(),
                    toAccount.getId(),
                    amount,
                    cleanDescription
            );
        }

        // Step 4b: Evaluate rule-based simulated fraud rules.
        FraudEvaluation fraudEval = fraudDetectionService.evaluateTransfer(
                userId,
                toAccount.getId(),
                verifiedBeneficiary,
                amount
        );
        if (fraudEval.triggered() && fraudEval.holdRequired()) {
            throw new FailedTransferException(
                    new BankException(
                            HttpStatus.UNPROCESSABLE_CONTENT,
                            ErrorCode.FRAUD_HOLD_TRIGGERED,
                            "Transfer held by simulated fraud rule (" + fraudEval.rulesSummary() + ")."
                    ),
                    fromAccount.getId(),
                    toAccount.getId(),
                    amount,
                    cleanDescription,
                    fraudEval.rulesSummary(),
                    fraudEval.riskScore()
            );
        }

        // Step 5: Persist transaction, balanced DEBIT/CREDIT ledger rows, and updated balances.
        Transaction tx = ledgerPostingService.postBalancedMovement(
                fromAccount,
                toAccount,
                sender,
                TransactionType.INTERNAL_TRANSFER,
                amount,
                cleanDescription,
                cleanCategory
        );

        if (fraudEval.triggered()) {
            fraudDetectionService.recordAlertInCurrentTx(fromAccount, tx, fraudEval);
        }

        String recipientName = resolveRecipientName(verifiedBeneficiary, toAccount);
        String senderBalanceAfter = MoneyUtil.format(fromAccount.getBalance());
        TransferResponse response = new TransferResponse(
                tx.getPublicId(),
                tx.getReference(),
                tx.getTransactionType(),
                tx.getStatus(),
                "DEBIT",
                MoneyUtil.format(amount),
                fromAccount.getPublicId(),
                MaskingUtil.maskAccountNumber(fromAccount.getAccountNumber()),
                MaskingUtil.maskAccountNumber(toAccount.getAccountNumber()),
                recipientName,
                tx.getDescription(),
                tx.getCategory(),
                senderBalanceAfter,
                tx.getCompletedAt() != null ? tx.getCompletedAt().toString() : null,
                tx.getCreatedAt().toString()
        );

        idempotencyService.storeResponse(sender, idempotencyKey, requestHash, HttpStatus.CREATED.value(), response);

        // Step 6: Publish post-commit notifications & emails for both sender and recipient.
        String senderFirstName = profileRepository.findByUserId(userId)
                .map(CustomerProfile::getFirstName)
                .orElse("Customer");
        eventPublisher.publishEvent(new TransactionCompletedEvent(
                userId,
                sender.getEmail(),
                senderFirstName,
                tx.getReference(),
                TransactionType.INTERNAL_TRANSFER,
                "DEBIT",
                MoneyUtil.format(amount),
                senderBalanceAfter,
                cleanDescription
        ));

        User recipientUser = toAccount.getUser();
        if (recipientUser != null && !recipientUser.getId().equals(userId)) {
            String recipientFirstName = profileRepository.findByUserId(recipientUser.getId())
                    .map(CustomerProfile::getFirstName)
                    .orElse("Customer");
            eventPublisher.publishEvent(new TransactionCompletedEvent(
                    recipientUser.getId(),
                    recipientUser.getEmail(),
                    recipientFirstName,
                    tx.getReference(),
                    TransactionType.INTERNAL_TRANSFER,
                    "CREDIT",
                    MoneyUtil.format(amount),
                    MoneyUtil.format(toAccount.getBalance()),
                    cleanDescription
            ));
        }

        return response;
    }

    private void validateAccountsForTransfer(
            Account fromAccount,
            Account toAccount,
            BigDecimal amount,
            String description) {
        if (fromAccount.getAccountType() != AccountType.SAVINGS || toAccount.getAccountType() != AccountType.SAVINGS) {
            throw new FailedTransferException(
                    new BankException(
                            HttpStatus.BAD_REQUEST,
                            ErrorCode.ILLEGAL_ACCOUNT_STATE,
                            "Only customer savings accounts may participate in transfers."
                    ),
                    fromAccount.getId(),
                    toAccount.getId(),
                    amount,
                    description
            );
        }
        if (fromAccount.getStatus() != AccountStatus.ACTIVE) {
            throw new FailedTransferException(
                    new BankException(
                            HttpStatus.BAD_REQUEST,
                            ErrorCode.ILLEGAL_ACCOUNT_STATE,
                            "Source account must be ACTIVE to initiate transfers."
                    ),
                    fromAccount.getId(),
                    toAccount.getId(),
                    amount,
                    description
            );
        }
        if (toAccount.getStatus() == AccountStatus.CLOSED || toAccount.getStatus() == AccountStatus.PENDING_KYC) {
            throw new FailedTransferException(
                    new BankException(
                            HttpStatus.BAD_REQUEST,
                            ErrorCode.ILLEGAL_ACCOUNT_STATE,
                            "Recipient account is not active."
                    ),
                    fromAccount.getId(),
                    toAccount.getId(),
                    amount,
                    description
            );
        }
        if (toAccount.getStatus() == AccountStatus.FROZEN && isBlockCreditsOnFrozenAccount()) {
            throw new FailedTransferException(
                    new BankException(
                            HttpStatus.BAD_REQUEST,
                            ErrorCode.ILLEGAL_ACCOUNT_STATE,
                            "Recipient account is frozen and cannot receive credits."
                    ),
                    fromAccount.getId(),
                    toAccount.getId(),
                    amount,
                    description
            );
        }
    }

    private void validateLimitsForTransfer(
            Long userId,
            Account fromAccount,
            Account toAccount,
            BigDecimal amount,
            String description) {
        TransferLimitService.EffectiveLimits limits = transferLimitService.resolveEffectiveLimits(userId);
        if (amount.compareTo(limits.perTransferLimit()) > 0) {
            throw new FailedTransferException(
                    new BankException(
                            HttpStatus.BAD_REQUEST,
                            ErrorCode.TRANSFER_LIMIT_EXCEEDED,
                            "Transfer exceeds per-transfer limit of ₹" + MoneyUtil.format(limits.perTransferLimit()) + "."
                    ),
                    fromAccount.getId(),
                    toAccount.getId(),
                    amount,
                    description
            );
        }
        if (limits.dailyUsed().add(amount).compareTo(limits.dailyLimit()) > 0) {
            throw new FailedTransferException(
                    new BankException(
                            HttpStatus.BAD_REQUEST,
                            ErrorCode.TRANSFER_LIMIT_EXCEEDED,
                            "Transfer exceeds remaining daily limit of ₹" + MoneyUtil.format(limits.dailyRemaining()) + "."
                    ),
                    fromAccount.getId(),
                    toAccount.getId(),
                    amount,
                    description
            );
        }
        if (limits.monthlyUsed().add(amount).compareTo(limits.monthlyLimit()) > 0) {
            throw new FailedTransferException(
                    new BankException(
                            HttpStatus.BAD_REQUEST,
                            ErrorCode.TRANSFER_LIMIT_EXCEEDED,
                            "Transfer exceeds remaining monthly limit of ₹" + MoneyUtil.format(limits.monthlyRemaining()) + "."
                    ),
                    fromAccount.getId(),
                    toAccount.getId(),
                    amount,
                    description
            );
        }
    }

    private boolean isBlockCreditsOnFrozenAccount() {
        return settingRepository.findBySettingKey("BLOCK_CREDITS_ON_FROZEN_ACCOUNT")
                .map(s -> Boolean.parseBoolean(s.getSettingValue().trim()))
                .orElse(false);
    }

    private String resolveRecipientName(Beneficiary beneficiary, Account toAccount) {
        if (beneficiary != null) {
            return beneficiary.getBeneficiaryName();
        }
        if (toAccount.getUser() == null) {
            return "NFP Account";
        }
        return profileRepository.findByUserId(toAccount.getUser().getId())
                .map(p -> (p.getFirstName() + " " + p.getLastName()).trim())
                .orElse("NFP Customer");
    }
}
