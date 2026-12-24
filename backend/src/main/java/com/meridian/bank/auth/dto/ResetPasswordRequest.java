package com.meridian.bank.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ResetPasswordRequest(
        @Schema(example = "aarav.sharma@example.com")
        @NotBlank(message = "Email is required")
        @Email(message = "Provide a valid email address")
        String email,

        @Schema(example = "482910")
        @NotBlank(message = "Reset code is required")
        @Pattern(regexp = "^\\d{6}$", message = "Reset code must be 6 digits")
        String otp,

        @Schema(example = "Updated!2026Secure")
        @NotBlank(message = "New password is required")
        @Size(min = 12, max = 128, message = "Password must be between 12 and 128 characters")
        String newPassword
) {
}
