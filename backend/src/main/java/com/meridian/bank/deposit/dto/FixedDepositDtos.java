package com.meridian.bank.deposit.dto;

import com.meridian.bank.deposit.entity.FixedDepositStatus;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public final class FixedDepositDtos {

    private FixedDepositDtos() {
    }

    public record OpenFixedDepositRequest(
            @NotBlank(message = "Source savings account is required.")
            String sourceAccountPublicId,

            @NotBlank(message = "Principal amount is required.")
            @Pattern(regexp = "^\\d+(\\.\\d{1,2})?$", message = "Enter a valid positive amount with up to two decimal places.")
            String principalAmount,

            @Min(value = 3, message = "Minimum fixed deposit tenure is 3 months.")
            @Max(value = 60, message = "Maximum fixed deposit tenure is 60 months.")
            int tenureMonths,

            @NotBlank(message = "Transaction PIN is required.")
            @Pattern(regexp = "^(\\d{4}|\\d{6})$", message = "Transaction PIN must be 4 or 6 digits.")
            String pin
    ) {
    }

    public record FixedDepositResponse(
            String publicId,
            String depositNumber,
            String sourceAccountPublicId,
            String sourceAccountNumberMasked,
            String principalAmount,
            String interestRate,
            int tenureMonths,
            String accruedInterest,
            String maturityAmount,
            String maturityDate,
            String lastAccruedDate,
            FixedDepositStatus status,
            String bookingTxReference,
            String payoutTxReference,
            String closedAt,
            String createdAt
    ) {
    }
}
