package com.meridian.bank.account.dto;

import com.meridian.bank.account.entity.KycDocumentType;
import com.meridian.bank.account.entity.KycReviewStatus;

public record KycDocumentResponse(
        String publicId,
        String customerPublicId,
        String customerName,
        String customerEmailMasked,
        KycDocumentType documentType,
        String documentNumberMasked,
        String originalFilename,
        String contentType,
        long fileSizeBytes,
        KycReviewStatus status,
        String rejectionReason,
        String createdAt,
        String reviewedAt
) {
}
