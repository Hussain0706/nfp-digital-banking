package com.meridian.bank.transfer.dto;

import com.meridian.bank.transaction.entity.TransactionStatus;
import com.meridian.bank.transaction.entity.TransactionType;

public record TransferResponse(
        String publicId,
        String reference,
        TransactionType transactionType,
        TransactionStatus status,
        String direction,
        String amount,
        String fromAccountPublicId,
        String fromAccountMasked,
        String toAccountMasked,
        String recipientName,
        String description,
        String category,
        String balanceAfter,
        String completedAt,
        String createdAt
) {
}
