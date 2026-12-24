package com.meridian.bank.transaction.dto;

import com.meridian.bank.account.dto.AccountResponse;

import java.util.List;

public record DashboardResponse(
        AccountResponse primaryAccount,
        String totalDeposits,
        String totalWithdrawals,
        String netThisMonth,
        List<TransactionSummaryResponse> recentTransactions,
        List<NotificationItem> latestNotifications,
        long unreadNotificationCount,
        List<MonthlySeriesPoint> monthlyIncomeVsExpense,
        List<CategorySpendPoint> spendingByCategory,
        boolean demoCashDeskEnabled
) {
    public record NotificationItem(
            String publicId,
            String eventType,
            String title,
            String message,
            boolean read,
            String createdAt
    ) {
    }

    public record MonthlySeriesPoint(
            String month,
            double income,
            double expense
    ) {
    }

    public record CategorySpendPoint(
            String category,
            double amount
    ) {
    }
}
