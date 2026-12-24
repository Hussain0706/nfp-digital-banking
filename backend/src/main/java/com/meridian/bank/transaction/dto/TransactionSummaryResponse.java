package com.meridian.bank.transaction.dto;

import com.meridian.bank.transaction.entity.TransactionStatus;
import com.meridian.bank.transaction.entity.TransactionType;

public record TransactionSummaryResponse(
        String publicId,
        String reference,
        TransactionType transactionType,
        TransactionStatus status,
        String direction,
        String amount,
        String balanceAfter,
        String description,
        String category,
        String counterpartyMasked,
        String completedAt,
        String createdAt
) {
}
