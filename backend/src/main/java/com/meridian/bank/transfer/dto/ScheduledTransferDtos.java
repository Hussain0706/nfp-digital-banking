package com.meridian.bank.transfer.dto;

import com.meridian.bank.transfer.entity.ScheduledFrequency;
import com.meridian.bank.transfer.entity.ScheduledTransferStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;

public final class ScheduledTransferDtos {

    private ScheduledTransferDtos() {
    }

    public record CreateScheduledTransferRequest(
            @NotBlank(message = "Source account is required.")
            String fromAccountPublicId,

            @NotBlank(message = "Beneficiary is required.")
            String beneficiaryPublicId,

            @NotBlank(message = "Transfer amount is required.")
            @Pattern(regexp = "^\\d+(\\.\\d{1,2})?$", message = "Enter a valid positive amount with up to two decimal places.")
            String amount,

            @NotNull(message = "Frequency is required.")
            ScheduledFrequency frequency,

            @NotNull(message = "First run timestamp is required.")
            Instant nextRunAt,

            LocalDate endDate,

            @Size(max = 255, message = "Description cannot exceed 255 characters.")
            String description,

            @Size(max = 64, message = "Category cannot exceed 64 characters.")
            String category,

            @NotBlank(message = "Transaction PIN is required.")
            @Pattern(regexp = "^(\\d{4}|\\d{6})$", message = "Transaction PIN must be 4 or 6 digits.")
            String pin
    ) {
    }

    public record ScheduledTransferResponse(
            String publicId,
            String fromAccountPublicId,
            String fromAccountNumberMasked,
            String beneficiaryPublicId,
            String beneficiaryName,
            String beneficiaryAccountMasked,
            String amount,
            ScheduledFrequency frequency,
            ScheduledTransferStatus status,
            String description,
            String category,
            String nextRunAt,
            String lastRunAt,
            String lastTransactionReference,
            int retryCount,
            String lastError,
            String endDate,
            String createdAt
    ) {
    }
}
