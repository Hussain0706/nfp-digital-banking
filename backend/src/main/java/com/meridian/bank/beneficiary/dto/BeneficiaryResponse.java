package com.meridian.bank.beneficiary.dto;

import com.meridian.bank.beneficiary.entity.BeneficiaryStatus;

public record BeneficiaryResponse(
        String publicId,
        String beneficiaryName,
        String accountNumberMasked,
        String ifscCode,
        String nickname,
        BeneficiaryStatus status,
        String activeAfter,
        long remainingCoolingSeconds,
        String createdAt
) {
}
