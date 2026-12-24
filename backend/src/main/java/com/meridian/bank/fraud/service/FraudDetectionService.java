package com.meridian.bank.fraud.service;

import com.meridian.bank.account.entity.Account;
import com.meridian.bank.account.repository.AccountRepository;
import com.meridian.bank.admin.entity.AuditOutcome;
import com.meridian.bank.admin.repository.AuditLogRepository;
import com.meridian.bank.admin.repository.SystemSettingRepository;
import com.meridian.bank.beneficiary.entity.Beneficiary;
import com.meridian.bank.fraud.entity.FraudAlert;
import com.meridian.bank.fraud.repository.FraudAlertRepository;
import com.meridian.bank.transaction.entity.Transaction;
import com.meridian.bank.transaction.repository.TransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

@Service
public class FraudDetectionService {

    private static final BigDecimal FIVE = new BigDecimal("5");
    private static final BigDecimal NEW_BENEFICIARY_THRESHOLD = new BigDecimal("50000.00");
    private static final List<String> CREDENTIAL_CHANGE_ACTIONS = List.of(
            "TRANSACTION_PIN_UPDATED",
            "TRANSACTION_PIN_RESET",
            "PASSWORD_CHANGED",
            "PASSWORD_RESET"
    );

    private final TransactionRepository transactionRepository;
    private final AuditLogRepository auditLogRepository;
    private final SystemSettingRepository systemSettingRepository;
    private final FraudAlertRepository fraudAlertRepository;
    private final AccountRepository accountRepository;

    public FraudDetectionService(
            TransactionRepository transactionRepository,
            AuditLogRepository auditLogRepository,
            SystemSettingRepository systemSettingRepository,
            FraudAlertRepository fraudAlertRepository,
            AccountRepository accountRepository) {
        this.transactionRepository = transactionRepository;
        this.auditLogRepository = auditLogRepository;
        this.systemSettingRepository = systemSettingRepository;
        this.fraudAlertRepository = fraudAlertRepository;
        this.accountRepository = accountRepository;
    }

    public record FraudEvaluation(
            boolean triggered,
            String rulesSummary,
            int riskScore,
            boolean holdRequired
    ) {
        public static FraudEvaluation clean() {
            return new FraudEvaluation(false, "", 0, false);
        }
    }

    @Transactional(readOnly = true)
    public FraudEvaluation evaluateTransfer(
            Long userId,
            Long toAccountId,
            Beneficiary beneficiary,
            BigDecimal amount) {
        Instant now = Instant.now();
        List<String> triggeredRules = new ArrayList<>();
        int score = 0;

        // Rule 1a: Amount > 5x customer's 90-day average transfer (requires >= 2 historical transfers).
        List<Object[]> stats90d = transactionRepository.summarizeCompletedTransferDebitsSince(
                userId, now.minus(90, ChronoUnit.DAYS)
        );
        if (!stats90d.isEmpty()) {
            long count90d = ((Number) stats90d.get(0)[0]).longValue();
            BigDecimal sum90d = stats90d.get(0)[1] instanceof BigDecimal bd
                    ? bd
                    : new BigDecimal(stats90d.get(0)[1].toString());
            if (count90d >= 2 && sum90d.compareTo(BigDecimal.ZERO) > 0) {
                BigDecimal avg90d = sum90d.divide(BigDecimal.valueOf(count90d), 2, RoundingMode.HALF_EVEN);
                if (amount.compareTo(avg90d.multiply(FIVE)) > 0) {
                    triggeredRules.add("AMOUNT_5X_90D_AVG");
                    score += 35;
                }
            }
        }

        // Rule 1b: Amount > ₹50,000 to a beneficiary added in the last 24 hours.
        if (beneficiary != null
                && beneficiary.getCreatedAt() != null
                && beneficiary.getCreatedAt().isAfter(now.minus(24, ChronoUnit.HOURS))
                && amount.compareTo(NEW_BENEFICIARY_THRESHOLD) > 0) {
            triggeredRules.add("NEW_BENEFICIARY_GT_50K");
            score += 35;
        }

        // Rule 2: 3 or more transfers to the same destination within 10 minutes (>= 2 prior completed).
        long recentToSame = transactionRepository.countCompletedTransfersToAccountSince(
                userId, toAccountId, now.minus(10, ChronoUnit.MINUTES)
        );
        if (recentToSame >= 2) {
            triggeredRules.add("REPEAT_BENEFICIARY_10M");
            score += 30;
        }

        // Rule 3: More than 10 transfers within one hour (>= 10 prior completed).
        long hourlyCount = transactionRepository.countCompletedTransfersSince(
                userId, now.minus(1, ChronoUnit.HOURS)
        );
        if (hourlyCount >= 10) {
            triggeredRules.add("HOURLY_VELOCITY_GT_10");
            score += 35;
        }

        // Rule 4: Transfer within 15 minutes of a PIN or password change/reset.
        boolean recentCredChange = auditLogRepository.existsByActorIdAndActionInAndOutcomeAndCreatedAtAfter(
                userId,
                CREDENTIAL_CHANGE_ACTIONS,
                AuditOutcome.SUCCESS,
                now.minus(15, ChronoUnit.MINUTES)
        );
        if (recentCredChange) {
            triggeredRules.add("RECENT_PIN_OR_PW_CHANGE");
            score += 25;
        }

        if (triggeredRules.isEmpty()) {
            return FraudEvaluation.clean();
        }

        int cappedScore = Math.min(100, score);
        String label = "Simulated risk indicator: " + String.join(", ", triggeredRules);
        if (label.length() > 100) {
            label = label.substring(0, 100);
        }

        boolean holdEnabled = systemSettingRepository.findBySettingKey("FRAUD_HOLD_ENABLED")
                .map(s -> "true".equalsIgnoreCase(s.getSettingValue().trim()))
                .orElse(false);

        return new FraudEvaluation(true, label, cappedScore, holdEnabled);
    }

    public FraudAlert recordAlertInCurrentTx(Account account, Transaction transaction, FraudEvaluation eval) {
        FraudAlert alert = new FraudAlert(account, transaction, eval.rulesSummary(), eval.riskScore());
        return fraudAlertRepository.save(alert);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordBlockedAlert(Long accountId, String rulesSummary, int riskScore) {
        if (accountId == null || rulesSummary == null || rulesSummary.isBlank()) {
            return;
        }
        Account account = accountRepository.findById(accountId).orElse(null);
        if (account == null) {
            return;
        }
        fraudAlertRepository.save(new FraudAlert(account, null, rulesSummary, riskScore));
    }
}
