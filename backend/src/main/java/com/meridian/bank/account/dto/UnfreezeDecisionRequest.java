package com.meridian.bank.account.dto;

import com.meridian.bank.account.entity.UnfreezeRequestStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record UnfreezeDecisionRequest(
        @NotNull(message = "Decision (APPROVED or REJECTED) is required.")
        UnfreezeRequestStatus decision,

        @NotBlank(message = "Decision note is required.")
        @Size(max = 500, message = "Decision note cannot exceed 500 characters.")
        String reason
) {
}
