package com.meridian.bank.transfer.service;

import com.meridian.bank.admin.repository.SystemSettingRepository;
import com.meridian.bank.common.util.MoneyUtil;
import com.meridian.bank.transaction.repository.TransactionRepository;
import com.meridian.bank.transfer.dto.TransferLimitsResponse;
import com.meridian.bank.transfer.entity.TransactionLimit;
import com.meridian.bank.transfer.repository.TransactionLimitRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

@Service
public class TransferLimitService {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final BigDecimal FALLBACK_PER_TRANSFER = new BigDecimal("100000.00");
    private static final BigDecimal FALLBACK_DAILY = new BigDecimal("200000.00");
    private static final BigDecimal FALLBACK_MONTHLY = new BigDecimal("1000000.00");

    private final TransactionLimitRepository limitRepository;
    private final SystemSettingRepository settingRepository;
    private final TransactionRepository transactionRepository;

    public TransferLimitService(
            TransactionLimitRepository limitRepository,
            SystemSettingRepository settingRepository,
            TransactionRepository transactionRepository) {
        this.limitRepository = limitRepository;
        this.settingRepository = settingRepository;
        this.transactionRepository = transactionRepository;
    }

    public record EffectiveLimits(
            BigDecimal perTransferLimit,
            BigDecimal dailyLimit,
            BigDecimal monthlyLimit,
            BigDecimal dailyUsed,
            BigDecimal monthlyUsed
    ) {
        public BigDecimal dailyRemaining() {
            return dailyLimit.subtract(dailyUsed).max(BigDecimal.ZERO);
        }

        public BigDecimal monthlyRemaining() {
            return monthlyLimit.subtract(monthlyUsed).max(BigDecimal.ZERO);
        }
    }

    @Transactional(readOnly = true)
    public EffectiveLimits resolveEffectiveLimits(Long userId) {
        TransactionLimit override = limitRepository.findByUserId(userId).orElse(null);

        BigDecimal perTransfer = override != null
                ? MoneyUtil.scale(override.getPerTransferLimit())
                : getSettingMoney("DEFAULT_PER_TRANSFER_LIMIT", FALLBACK_PER_TRANSFER);
        BigDecimal daily = override != null
                ? MoneyUtil.scale(override.getDailyLimit())
                : getSettingMoney("DEFAULT_DAILY_LIMIT", FALLBACK_DAILY);
        BigDecimal monthly = override != null
                ? MoneyUtil.scale(override.getMonthlyLimit())
                : getSettingMoney("DEFAULT_MONTHLY_LIMIT", FALLBACK_MONTHLY);

        LocalDate todayIst = LocalDate.now(IST);
        Instant startOfDay = todayIst.atStartOfDay(IST).toInstant();
        Instant startOfMonth = todayIst.withDayOfMonth(1).atStartOfDay(IST).toInstant();

        BigDecimal dailyUsed = MoneyUtil.scale(
                transactionRepository.sumCompletedTransferDebitsSince(userId, startOfDay)
        );
        BigDecimal monthlyUsed = MoneyUtil.scale(
                transactionRepository.sumCompletedTransferDebitsSince(userId, startOfMonth)
        );

        return new EffectiveLimits(perTransfer, daily, monthly, dailyUsed, monthlyUsed);
    }

    @Transactional(readOnly = true)
    public TransferLimitsResponse getLimitsSummary(Long userId) {
        EffectiveLimits limits = resolveEffectiveLimits(userId);
        return new TransferLimitsResponse(
                MoneyUtil.format(limits.perTransferLimit()),
                MoneyUtil.format(limits.dailyLimit()),
                MoneyUtil.format(limits.dailyUsed()),
                MoneyUtil.format(limits.dailyRemaining()),
                MoneyUtil.format(limits.monthlyLimit()),
                MoneyUtil.format(limits.monthlyUsed()),
                MoneyUtil.format(limits.monthlyRemaining())
        );
    }

    private BigDecimal getSettingMoney(String key, BigDecimal fallback) {
        return settingRepository.findBySettingKey(key)
                .map(s -> {
                    try {
                        return MoneyUtil.scale(new BigDecimal(s.getSettingValue().trim()));
                    } catch (NumberFormatException ex) {
                        return fallback;
                    }
                })
                .orElse(fallback);
    }
}
