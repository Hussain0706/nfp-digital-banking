package com.meridian.bank.statement.dto;

import com.meridian.bank.transaction.entity.TransactionType;

import java.util.List;

public record StatementSummaryResponse(
        String accountPublicId,
        String accountNumberMasked,
        String ifscCode,
        String branchName,
        String accountHolderName,
        String fromDate,
        String toDate,
        String openingBalance,
        String totalCredits,
        String totalDebits,
        String closingBalance,
        int entryCount,
        List<StatementLineItem> lines
) {
    public record StatementLineItem(
            String createdAt,
            String reference,
            TransactionType transactionType,
            String description,
            String counterpartyMasked,
            String direction,
            String debitAmount,
            String creditAmount,
            String balanceAfter
    ) {
    }
}
