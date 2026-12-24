package com.meridian.bank.account.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record RevealAccountRequest(
        @NotBlank(message = "Transaction PIN is required")
        @Pattern(regexp = "^(\\d{4}|\\d{6})$", message = "Transaction PIN must be 4 or 6 digits")
        String pin
) {
}
