package com.meridian.bank.transfer.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateTransferRequest(
        @NotBlank(message = "Source account is required.")
        String fromAccountPublicId,

        String beneficiaryPublicId,

        @Pattern(regexp = "^(\\d{12})?$", message = "Account number must be 12 digits.")
        String toAccountNumber,

        @NotBlank(message = "Transfer amount is required.")
        @Pattern(regexp = "^\\d+(\\.\\d{1,2})?$", message = "Enter a valid positive amount with up to two decimal places.")
        String amount,

        @Size(max = 255, message = "Description cannot exceed 255 characters.")
        String description,

        @Size(max = 64, message = "Category cannot exceed 64 characters.")
        String category,

        @NotBlank(message = "Transaction PIN is required.")
        @Pattern(regexp = "^(\\d{4}|\\d{6})$", message = "Transaction PIN must be 4 or 6 digits.")
        String pin
) {
}
