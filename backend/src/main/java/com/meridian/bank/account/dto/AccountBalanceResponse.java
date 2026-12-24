package com.meridian.bank.account.dto;

public record AccountBalanceResponse(
        String publicId,
        String accountNumberMasked,
        String balance,
        String minimumBalance,
        String availableBalance
) {
}
