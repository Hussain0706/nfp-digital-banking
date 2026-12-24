package com.meridian.bank.analytics.service;

import com.meridian.bank.account.entity.Account;
import com.meridian.bank.account.repository.AccountRepository;
import com.meridian.bank.analytics.dto.SpendingAnalyticsDtos.CategorySpendItem;
import com.meridian.bank.analytics.dto.SpendingAnalyticsDtos.MonthlyFlowPoint;
import com.meridian.bank.analytics.dto.SpendingAnalyticsDtos.SpendingAnalyticsResponse;
import com.meridian.bank.analytics.dto.SpendingAnalyticsDtos.TopPayeeItem;
import com.meridian.bank.beneficiary.entity.Beneficiary;
import com.meridian.bank.beneficiary.repository.BeneficiaryRepository;
import com.meridian.bank.common.util.MaskingUtil;
import com.meridian.bank.common.util.MoneyUtil;
import com.meridian.bank.transaction.entity.LedgerEntry;
import com.meridian.bank.transaction.entity.LedgerEntryType;
import com.meridian.bank.transaction.entity.Transaction;
import com.meridian.bank.transaction.entity.TransactionType;
import com.meridian.bank.transaction.repository.LedgerEntryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class SpendingAnalyticsService {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter MONTH_LABEL = DateTimeFormatter.ofPattern("MMM yy");

    private final AccountRepository accountRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final BeneficiaryRepository beneficiaryRepository;

    public SpendingAnalyticsService(
            AccountRepository accountRepository,
            LedgerEntryRepository ledgerEntryRepository,
            BeneficiaryRepository beneficiaryRepository) {
        this.accountRepository = accountRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.beneficiaryRepository = beneficiaryRepository;
    }

    @Transactional(readOnly = true)
    public SpendingAnalyticsResponse getSpendingAnalytics(Long userId, int months) {
        int clampedMonths = Math.min(Math.max(months, 1), 12);
        YearMonth currentMonth = YearMonth.now(IST);
        YearMonth startMonth = currentMonth.minusMonths(clampedMonths - 1L);
        Instant startInstant = startMonth.atDay(1).atStartOfDay(IST).toInstant();
        Instant endExclusive = currentMonth.plusMonths(1).atDay(1).atStartOfDay(IST).toInstant();

        Map<YearMonth, BigDecimal[]> monthlyBuckets = new LinkedHashMap<>();
        for (int i = 0; i < clampedMonths; i++) {
            monthlyBuckets.put(startMonth.plusMonths(i), new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
        }

        List<Account> accounts = accountRepository.findByUserIdOrderByCreatedAtAsc(userId);
        Map<String, String> beneficiaryNamesByAccount = new HashMap<>();
        for (Beneficiary b : beneficiaryRepository.findByUserIdAndDeletedFalseOrderByCreatedAtDesc(userId)) {
            beneficiaryNamesByAccount.putIfAbsent(b.getAccountNumber(), b.getBeneficiaryName());
        }

        BigDecimal totalIncome = BigDecimal.ZERO;
        BigDecimal totalExpense = BigDecimal.ZERO;
        Map<String, CategoryAccumulator> categories = new LinkedHashMap<>();
        Map<String, PayeeAccumulator> payees = new LinkedHashMap<>();

        for (Account acct : accounts) {
            List<LedgerEntry> entries = ledgerEntryRepository
                    .findByAccountIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThanOrderByCreatedAtAscIdAsc(
                            acct.getId(), startInstant, endExclusive
                    );
            for (LedgerEntry entry : entries) {
                Transaction tx = entry.getTransaction();
                BigDecimal amt = entry.getAmount();
                YearMonth ym = YearMonth.from(entry.getCreatedAt().atZone(IST));
                BigDecimal[] bucket = monthlyBuckets.get(ym);

                if (entry.getEntryType() == LedgerEntryType.CREDIT) {
                    totalIncome = totalIncome.add(amt);
                    if (bucket != null) {
                        bucket[0] = bucket[0].add(amt);
                    }
                } else {
                    totalExpense = totalExpense.add(amt);
                    if (bucket != null) {
                        bucket[1] = bucket[1].add(amt);
                    }

                    String cat = (tx.getCategory() != null && !tx.getCategory().isBlank())
                            ? tx.getCategory().trim()
                            : "General";
                    CategoryAccumulator catAcc = categories.computeIfAbsent(cat, k -> new CategoryAccumulator());
                    catAcc.amount = catAcc.amount.add(amt);
                    catAcc.count++;

                    if (tx.getTransactionType() == TransactionType.INTERNAL_TRANSFER) {
                        Account target = tx.getToAccount();
                        if (target.getSystemAccountCode() == null) {
                            String acctNum = target.getAccountNumber();
                            PayeeAccumulator payeeAcc = payees.computeIfAbsent(acctNum, k -> new PayeeAccumulator(
                                    MaskingUtil.maskAccountNumber(acctNum),
                                    beneficiaryNamesByAccount.getOrDefault(
                                            acctNum,
                                            target.getUser() != null ? target.getUser().getEmail() : "Recipient"
                                    )
                            ));
                            payeeAcc.amount = payeeAcc.amount.add(amt);
                            payeeAcc.count++;
                        }
                    }
                }
            }
        }

        BigDecimal scaledIncome = MoneyUtil.scale(totalIncome);
        BigDecimal scaledExpense = MoneyUtil.scale(totalExpense);
        BigDecimal netSavings = MoneyUtil.scale(scaledIncome.subtract(scaledExpense));
        double savingsRate = scaledIncome.compareTo(BigDecimal.ZERO) > 0
                ? netSavings.multiply(new BigDecimal("100"))
                        .divide(scaledIncome, 2, RoundingMode.HALF_EVEN)
                        .doubleValue()
                : 0.0;

        List<MonthlyFlowPoint> monthlyFlow = monthlyBuckets.entrySet().stream()
                .map(e -> new MonthlyFlowPoint(
                        e.getKey().format(MONTH_LABEL),
                        e.getValue()[0].doubleValue(),
                        e.getValue()[1].doubleValue()
                ))
                .toList();

        List<CategorySpendItem> categoryItems = categories.entrySet().stream()
                .sorted(Comparator.comparing((Map.Entry<String, CategoryAccumulator> e) -> e.getValue().amount).reversed())
                .map(e -> {
                    BigDecimal catAmt = MoneyUtil.scale(e.getValue().amount);
                    double share = scaledExpense.compareTo(BigDecimal.ZERO) > 0
                            ? catAmt.multiply(new BigDecimal("100"))
                                    .divide(scaledExpense, 2, RoundingMode.HALF_EVEN)
                                    .doubleValue()
                            : 0.0;
                    return new CategorySpendItem(
                            e.getKey(),
                            MoneyUtil.format(catAmt),
                            catAmt.doubleValue(),
                            share,
                            e.getValue().count
                    );
                })
                .toList();

        List<TopPayeeItem> topPayees = payees.values().stream()
                .sorted(Comparator.comparing((PayeeAccumulator p) -> p.amount).reversed())
                .limit(8)
                .map(p -> new TopPayeeItem(
                        p.maskedAccount,
                        p.label,
                        MoneyUtil.format(MoneyUtil.scale(p.amount)),
                        p.count
                ))
                .toList();

        return new SpendingAnalyticsResponse(
                clampedMonths,
                MoneyUtil.format(scaledIncome),
                MoneyUtil.format(scaledExpense),
                MoneyUtil.format(netSavings),
                savingsRate,
                monthlyFlow,
                categoryItems,
                topPayees
        );
    }

    private static final class CategoryAccumulator {
        BigDecimal amount = BigDecimal.ZERO;
        long count = 0;
    }

    private static final class PayeeAccumulator {
        final String maskedAccount;
        final String label;
        BigDecimal amount = BigDecimal.ZERO;
        long count = 0;

        PayeeAccumulator(String maskedAccount, String label) {
            this.maskedAccount = maskedAccount;
            this.label = label;
        }
    }
}
