package com.meridian.bank.beneficiary.controller;

import com.meridian.bank.beneficiary.dto.BeneficiaryResponse;
import com.meridian.bank.beneficiary.dto.CreateBeneficiaryRequest;
import com.meridian.bank.beneficiary.service.BeneficiaryService;
import com.meridian.bank.common.security.BankUserPrincipal;
import com.meridian.bank.common.util.MaskingUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/beneficiaries")
@Tag(name = "Beneficiaries", description = "Customer payee management and cooling period activation")
public class BeneficiaryController {

    private final BeneficiaryService beneficiaryService;

    public BeneficiaryController(BeneficiaryService beneficiaryService) {
        this.beneficiaryService = beneficiaryService;
    }

    @PostMapping
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Add a verified beneficiary (starts cooling period)")
    public ResponseEntity<BeneficiaryResponse> addBeneficiary(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @Valid @RequestBody CreateBeneficiaryRequest request,
            HttpServletRequest httpRequest) {
        BeneficiaryResponse response = beneficiaryService.addBeneficiary(
                principal.getUserId(),
                request,
                MaskingUtil.extractClientIp(httpRequest)
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "List active and pending beneficiaries for current customer")
    public ResponseEntity<List<BeneficiaryResponse>> listBeneficiaries(
            @AuthenticationPrincipal BankUserPrincipal principal) {
        return ResponseEntity.ok(beneficiaryService.listMyBeneficiaries(principal.getUserId()));
    }

    @DeleteMapping("/{publicId}")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Soft-delete a beneficiary")
    public ResponseEntity<Void> deleteBeneficiary(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @PathVariable String publicId,
            HttpServletRequest httpRequest) {
        beneficiaryService.deleteBeneficiary(
                principal.getUserId(),
                publicId,
                MaskingUtil.extractClientIp(httpRequest)
        );
        return ResponseEntity.noContent().build();
    }
}
