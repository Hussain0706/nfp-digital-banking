package com.meridian.bank.account.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AccountStatusActionRequest(
        @NotBlank(message = "A clear reason is required.")
        @Size(max = 500, message = "Reason cannot exceed 500 characters.")
        String reason
) {
}
