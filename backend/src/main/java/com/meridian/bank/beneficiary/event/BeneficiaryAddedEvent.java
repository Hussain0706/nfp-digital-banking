package com.meridian.bank.beneficiary.event;

public record BeneficiaryAddedEvent(
        Long userId,
        String email,
        String firstName,
        String beneficiaryName,
        String accountNumberMasked,
        long coolingMinutes
) {
}
