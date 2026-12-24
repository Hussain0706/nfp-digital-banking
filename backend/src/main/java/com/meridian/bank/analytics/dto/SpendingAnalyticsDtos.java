package com.meridian.bank.analytics.dto;

import java.util.List;

public final class SpendingAnalyticsDtos {

    private SpendingAnalyticsDtos() {
    }

    public record MonthlyFlowPoint(
            String month,
            double income,
            double expense
    ) {
    }

    public record CategorySpendItem(
            String category,
            String totalAmount,
            double amountNumeric,
            double sharePercent,
            long transactionCount
    ) {
    }

    public record TopPayeeItem(
            String accountNumberMasked,
            String recipientLabel,
            String totalAmount,
            long transferCount
    ) {
    }

    public record SpendingAnalyticsResponse(
            int monthsCovered,
            String totalIncome,
            String totalExpense,
            String netSavings,
            double savingsRatePercent,
            List<MonthlyFlowPoint> monthlyIncomeVsExpense,
            List<CategorySpendItem> categories,
            List<TopPayeeItem> topPayees
    ) {
    }
}
