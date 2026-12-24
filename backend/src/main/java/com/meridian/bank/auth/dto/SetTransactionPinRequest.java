package com.meridian.bank.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record SetTransactionPinRequest(
        @Schema(example = "4829")
        @NotBlank(message = "Transaction PIN is required")
        @Pattern(regexp = "^(\\d{4}|\\d{6})$", message = "Transaction PIN must be 4 or 6 digits")
        String pin,

        @Schema(description = "Required only when updating an existing PIN")
        @Pattern(regexp = "^(\\d{4}|\\d{6})$", message = "Current PIN must be 4 or 6 digits")
        String currentPin
) {
}
