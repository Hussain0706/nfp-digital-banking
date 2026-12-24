package com.meridian.bank.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record VerifyOtpRequest(
        @Schema(example = "aarav.sharma@example.com")
        @NotBlank(message = "Email is required")
        @Email(message = "Provide a valid email address")
        String email,

        @Schema(example = "482910")
        @NotBlank(message = "OTP code is required")
        @Pattern(regexp = "^\\d{6}$", message = "OTP must be a 6-digit code")
        String otp
) {
}
