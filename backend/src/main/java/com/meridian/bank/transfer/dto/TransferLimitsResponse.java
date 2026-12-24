package com.meridian.bank.transfer.dto;

public record TransferLimitsResponse(
        String perTransferLimit,
        String dailyLimit,
        String dailyUsed,
        String dailyRemaining,
        String monthlyLimit,
        String monthlyUsed,
        String monthlyRemaining
) {
}
