package com.meridian.bank.transaction.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CashDeskRequest(
        @Schema(description = "Public UUID of the customer savings account")
        @NotBlank(message = "Account ID is required")
        String accountPublicId,

        @Schema(example = "5000.00")
        @NotBlank(message = "Amount is required")
        String amount,

        @Schema(example = "Demo cash desk deposit")
        @Size(max = 200, message = "Description must be at most 200 characters")
        String description,

        @Schema(example = "Cash Desk")
        @Size(max = 64, message = "Category must be at most 64 characters")
        String category
) {
}
