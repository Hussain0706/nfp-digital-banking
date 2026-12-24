package com.meridian.bank.account.dto;

public record RevealAccountResponse(
        String publicId,
        String accountNumber
) {
}
