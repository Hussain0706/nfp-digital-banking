package com.meridian.bank.transaction.service;

import com.meridian.bank.account.dto.AccountResponse;
import com.meridian.bank.account.entity.Account;
import com.meridian.bank.account.mapper.AccountMapper;
import com.meridian.bank.account.repository.AccountRepository;
import com.meridian.bank.account.repository.AccountStatusHistoryRepository;
import com.meridian.bank.common.util.MaskingUtil;
import com.meridian.bank.common.util.MoneyUtil;
import com.meridian.bank.notification.repository.NotificationRepository;
import com.meridian.bank.transaction.dto.DashboardResponse;
import com.meridian.bank.transaction.dto.TransactionSummaryResponse;
import com.meridian.bank.transaction.entity.LedgerEntry;
import com.meridian.bank.transaction.entity.LedgerEntryType;
import com.meridian.bank.transaction.entity.Transaction;
import com.meridian.bank.transaction.entity.TransactionType;
import com.meridian.bank.transaction.repository.LedgerEntryRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class DashboardService {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter MONTH_LABEL = DateTimeFormatter.ofPattern("MMM yy");

    private final AccountRepository accountRepository;
    private final AccountStatusHistoryRepository historyRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final NotificationRepository notificationRepository;
    private final AccountMapper accountMapper;
    private final boolean demoCashDeskEnabled;

    public DashboardService(
            AccountRepository accountRepository,
            AccountStatusHistoryRepository historyRepository,
            LedgerEntryRepository ledgerEntryRepository,
            NotificationRepository notificationRepository,
            AccountMapper accountMapper,
            @Value("${app.bank.demo-cash-desk-enabled:false}") boolean demoCashDeskEnabled) {
        this.accountRepository = accountRepository;
        this.historyRepository = historyRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.notificationRepository = notificationRepository;
        this.accountMapper = accountMapper;
        this.demoCashDeskEnabled = demoCashDeskEnabled;
    }

    @Transactional(readOnly = true)
    public DashboardResponse getCustomerDashboard(Long userId) {
        List<Account> accounts = accountRepository.findByUserIdOrderByCreatedAtAsc(userId);
        Account primary = accounts.isEmpty() ? null : accounts.get(0);

        AccountResponse primaryDto = primary != null
                ? accountMapper.toAccountResponse(
                        primary,
                        historyRepository.findByAccountIdOrderByCreatedAtDesc(primary.getId())
                )
                : null;

        List<DashboardResponse.NotificationItem> notifications = notificationRepository
                .findByUserIdOrderByCreatedAtDesc(userId, PageRequest.of(0, 5))
                .stream()
                .map(n -> new DashboardResponse.NotificationItem(
                        n.getPublicId(),
                        n.getEventType(),
                        n.getTitle(),
                        n.getMessage(),
                        n.isRead(),
                        n.getCreatedAt().toString()
                ))
                .toList();
        long unreadCount = notificationRepository.countByUserIdAndReadFalse(userId);

        if (primary == null) {
            return new DashboardResponse(
                    null,
                    "0.00",
                    "0.00",
                    "0.00",
                    List.of(),
                    notifications,
                    unreadCount,
                    buildEmptyMonthlySeries(),
                    List.of(),
                    demoCashDeskEnabled
            );
        }

        List<LedgerEntry> allEntries = ledgerEntryRepository.findByAccountIdOrderByCreatedAtDescIdDesc(primary.getId());
        BigDecimal totalDeposits = BigDecimal.ZERO;
        BigDecimal totalWithdrawals = BigDecimal.ZERO;
        BigDecimal netThisMonth = BigDecimal.ZERO;
        YearMonth currentMonth = YearMonth.now(IST);

        Map<YearMonth, BigDecimal[]> monthlyBuckets = new LinkedHashMap<>();
        for (int i = 5; i >= 0; i--) {
            monthlyBuckets.put(currentMonth.minusMonths(i), new BigDecimal[]{BigDecimal.ZERO, BigDecimal.ZERO});
        }
        Map<String, BigDecimal> categorySpend = new LinkedHashMap<>();

        for (LedgerEntry entry : allEntries) {
            Transaction tx = entry.getTransaction();
            BigDecimal amt = entry.getAmount();
            boolean isCredit = entry.getEntryType() == LedgerEntryType.CREDIT;
            if (isCredit) {
                totalDeposits = totalDeposits.add(amt);
            } else {
                totalWithdrawals = totalWithdrawals.add(amt);
                String cat = (tx.getCategory() != null && !tx.getCategory().isBlank())
                        ? tx.getCategory()
                        : "General";
                categorySpend.merge(cat, amt, BigDecimal::add);
            }

            YearMonth entryMonth = YearMonth.from(entry.getCreatedAt().atZone(IST));
            if (entryMonth.equals(currentMonth)) {
                netThisMonth = isCredit ? netThisMonth.add(amt) : netThisMonth.subtract(amt);
            }
            BigDecimal[] bucket = monthlyBuckets.get(entryMonth);
            if (bucket != null) {
                if (isCredit) {
                    bucket[0] = bucket[0].add(amt);
                } else {
                    bucket[1] = bucket[1].add(amt);
                }
            }
        }

        List<TransactionSummaryResponse> recentTransactions = allEntries.stream()
                .limit(8)
                .map(entry -> toSummary(entry, primary.getId()))
                .toList();

        List<DashboardResponse.MonthlySeriesPoint> monthlySeries = monthlyBuckets.entrySet().stream()
                .map(e -> new DashboardResponse.MonthlySeriesPoint(
                        e.getKey().format(MONTH_LABEL),
                        e.getValue()[0].doubleValue(),
                        e.getValue()[1].doubleValue()
                ))
                .toList();

        List<DashboardResponse.CategorySpendPoint> categoryPoints = categorySpend.entrySet().stream()
                .sorted((a, b) -> b.getValue().compareTo(a.getValue()))
                .limit(6)
                .map(e -> new DashboardResponse.CategorySpendPoint(e.getKey(), e.getValue().doubleValue()))
                .toList();

        return new DashboardResponse(
                primaryDto,
                MoneyUtil.format(totalDeposits),
                MoneyUtil.format(totalWithdrawals),
                MoneyUtil.format(netThisMonth),
                recentTransactions,
                notifications,
                unreadCount,
                monthlySeries,
                categoryPoints,
                demoCashDeskEnabled
        );
    }

    private TransactionSummaryResponse toSummary(LedgerEntry entry, Long ownAccountId) {
        Transaction tx = entry.getTransaction();
        String direction = entry.getEntryType().name();
        String counterparty;
        if (tx.getTransactionType() == TransactionType.DEPOSIT || tx.getTransactionType() == TransactionType.WITHDRAWAL) {
            counterparty = "Demo Cash Desk";
        } else {
            Account other = tx.getFromAccount().getId().equals(ownAccountId) ? tx.getToAccount() : tx.getFromAccount();
            counterparty = MaskingUtil.maskAccountNumber(other.getAccountNumber());
        }

        return new TransactionSummaryResponse(
                tx.getPublicId(),
                tx.getReference(),
                tx.getTransactionType(),
                tx.getStatus(),
                direction,
                MoneyUtil.format(entry.getAmount()),
                MoneyUtil.format(entry.getBalanceAfter()),
                tx.getDescription(),
                tx.getCategory(),
                counterparty,
                tx.getCompletedAt() != null ? tx.getCompletedAt().toString() : null,
                tx.getCreatedAt().toString()
        );
    }

    private List<DashboardResponse.MonthlySeriesPoint> buildEmptyMonthlySeries() {
        YearMonth current = YearMonth.now(IST);
        List<DashboardResponse.MonthlySeriesPoint> points = new ArrayList<>();
        for (int i = 5; i >= 0; i--) {
            points.add(new DashboardResponse.MonthlySeriesPoint(current.minusMonths(i).format(MONTH_LABEL), 0, 0));
        }
        return points;
    }
}
