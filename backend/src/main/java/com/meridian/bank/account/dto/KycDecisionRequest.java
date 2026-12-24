package com.meridian.bank.account.dto;

import com.meridian.bank.account.entity.KycReviewStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record KycDecisionRequest(
        @Schema(example = "APPROVED")
        @NotNull(message = "Decision is required (APPROVED or REJECTED)")
        KycReviewStatus decision,

        @Schema(example = "Placeholder identity document verified")
        @NotBlank(message = "A review reason is required")
        @Size(max = 500, message = "Reason must be at most 500 characters")
        String reason
) {
}
