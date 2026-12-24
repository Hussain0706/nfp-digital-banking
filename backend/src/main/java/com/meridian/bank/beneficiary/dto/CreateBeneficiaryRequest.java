package com.meridian.bank.beneficiary.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateBeneficiaryRequest(
        @Schema(example = "Priya Nair")
        @NotBlank(message = "Beneficiary name is required")
        @Size(max = 150, message = "Beneficiary name must be at most 150 characters")
        String beneficiaryName,

        @Schema(example = "000184920314")
        @NotBlank(message = "Account number is required")
        @Pattern(regexp = "^\\d{12}$", message = "Account number must be 12 digits")
        String accountNumber,

        @Schema(example = "MTBK0000001")
        @NotBlank(message = "IFSC code is required")
        @Pattern(regexp = "^MTBK\\d{7}$", message = "Provide a valid NFP IFSC code (e.g. MTBK0000001)")
        String ifscCode,

        @Schema(example = "Priya")
        @Size(max = 80, message = "Nickname must be at most 80 characters")
        String nickname
) {
}
