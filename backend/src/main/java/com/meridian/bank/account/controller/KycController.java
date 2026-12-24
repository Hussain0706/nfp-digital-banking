package com.meridian.bank.account.controller;

import com.meridian.bank.account.dto.KycDocumentResponse;
import com.meridian.bank.account.entity.KycDocumentType;
import com.meridian.bank.account.service.KycService;
import com.meridian.bank.common.security.BankUserPrincipal;
import com.meridian.bank.common.util.MaskingUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api/v1/kyc")
@Tag(name = "KYC", description = "Customer placeholder KYC document upload and status")
public class KycController {

    private final KycService kycService;

    public KycController(KycService kycService) {
        this.kycService = kycService;
    }

    @PostMapping(value = "/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Upload a placeholder KYC document (JPG, PNG, or PDF, max 2 MB)")
    public ResponseEntity<KycDocumentResponse> uploadDocument(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @RequestParam("documentType") KycDocumentType documentType,
            @RequestParam("documentNumberMasked") String documentNumberMasked,
            @RequestParam("file") MultipartFile file,
            HttpServletRequest httpRequest) {
        KycDocumentResponse response = kycService.submitDocument(
                principal.getUserId(),
                documentType,
                documentNumberMasked,
                file,
                MaskingUtil.extractClientIp(httpRequest)
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/documents")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "List current customer's submitted KYC documents")
    public ResponseEntity<List<KycDocumentResponse>> myDocuments(
            @AuthenticationPrincipal BankUserPrincipal principal) {
        return ResponseEntity.ok(kycService.getMyDocuments(principal.getUserId()));
    }
}
