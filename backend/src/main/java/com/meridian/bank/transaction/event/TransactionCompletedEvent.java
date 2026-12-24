package com.meridian.bank.transaction.event;

import com.meridian.bank.transaction.entity.TransactionType;

public record TransactionCompletedEvent(
        Long userId,
        String email,
        String firstName,
        String reference,
        TransactionType type,
        String direction,
        String amountFormatted,
        String balanceAfterFormatted,
        String description
) {
}
