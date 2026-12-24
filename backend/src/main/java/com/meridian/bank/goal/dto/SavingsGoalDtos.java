package com.meridian.bank.goal.dto;

import com.meridian.bank.goal.entity.SavingsGoalStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

public final class SavingsGoalDtos {

    private SavingsGoalDtos() {
    }

    public record CreateGoalRequest(
            @NotBlank(message = "Source savings account is required.")
            String sourceAccountPublicId,

            @NotBlank(message = "Goal name is required.")
            @Size(min = 2, max = 80, message = "Goal name must be between 2 and 80 characters.")
            String name,

            @NotBlank(message = "Target amount is required.")
            @Pattern(regexp = "^\\d+(\\.\\d{1,2})?$", message = "Enter a valid positive amount.")
            String targetAmount,

            LocalDate targetDate
    ) {
    }

    public record ContributeGoalRequest(
            @NotBlank(message = "Contribution amount is required.")
            @Pattern(regexp = "^\\d+(\\.\\d{1,2})?$", message = "Enter a valid positive amount.")
            String amount,

            @NotBlank(message = "Transaction PIN is required.")
            @Pattern(regexp = "^(\\d{4}|\\d{6})$", message = "Transaction PIN must be 4 or 6 digits.")
            String pin
    ) {
    }

    public record SavingsGoalResponse(
            String publicId,
            String sourceAccountPublicId,
            String sourceAccountNumberMasked,
            String name,
            String targetAmount,
            String currentAmount,
            double progressPercent,
            String targetDate,
            SavingsGoalStatus status,
            String completedAt,
            String createdAt
    ) {
    }
}
