package com.meridian.bank.transaction.dto;

import com.meridian.bank.transaction.entity.LedgerEntryType;
import com.meridian.bank.transaction.entity.TransactionStatus;
import com.meridian.bank.transaction.entity.TransactionType;

import java.util.List;

public record TransactionDetailResponse(
        String publicId,
        String reference,
        TransactionType transactionType,
        TransactionStatus status,
        String direction,
        String amount,
        String balanceAfter,
        String fromAccountMasked,
        String toAccountMasked,
        String counterpartyMasked,
        String description,
        String category,
        String failureCode,
        String failureReason,
        String completedAt,
        String createdAt,
        List<LedgerLineItem> ledgerEntries
) {
    public record LedgerLineItem(
            String accountMasked,
            LedgerEntryType entryType,
            String amount,
            String balanceAfter
    ) {
    }
}
