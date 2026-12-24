package com.meridian.bank.transaction.controller;

import com.meridian.bank.common.security.BankUserPrincipal;
import com.meridian.bank.statement.service.StatementPdfGenerator;
import com.meridian.bank.transaction.dto.TransactionDetailResponse;
import com.meridian.bank.transaction.dto.TransactionSummaryResponse;
import com.meridian.bank.transaction.entity.TransactionStatus;
import com.meridian.bank.transaction.entity.TransactionType;
import com.meridian.bank.transaction.service.TransactionQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;

@RestController
@RequestMapping("/api/v1/transactions")
@Tag(name = "Transactions", description = "Search, filter, detail inspection, and PDF receipts")
public class TransactionController {

    private final TransactionQueryService queryService;
    private final StatementPdfGenerator pdfGenerator;

    public TransactionController(TransactionQueryService queryService, StatementPdfGenerator pdfGenerator) {
        this.queryService = queryService;
        this.pdfGenerator = pdfGenerator;
    }

    @GetMapping
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Search and filter customer transactions with pagination")
    public ResponseEntity<Page<TransactionSummaryResponse>> search(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @RequestParam(required = false) String query,
            @RequestParam(required = false) String accountPublicId,
            @RequestParam(required = false) TransactionType type,
            @RequestParam(required = false) TransactionStatus status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(required = false) BigDecimal minAmount,
            @RequestParam(required = false) BigDecimal maxAmount,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return ResponseEntity.ok(queryService.searchMyTransactions(
                principal.getUserId(),
                query,
                accountPublicId,
                type,
                status,
                fromDate,
                toDate,
                minAmount,
                maxAmount,
                page,
                size
        ));
    }

    @GetMapping("/{reference}")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Get full details for one customer transaction by reference")
    public ResponseEntity<TransactionDetailResponse> detail(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @PathVariable String reference) {
        return ResponseEntity.ok(queryService.getMyTransactionDetail(principal.getUserId(), reference));
    }

    @GetMapping(value = "/{reference}/receipt", produces = MediaType.APPLICATION_PDF_VALUE)
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Download official PDF receipt for a customer transaction")
    public ResponseEntity<byte[]> receipt(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @PathVariable String reference) {
        TransactionDetailResponse detail = queryService.getMyTransactionDetail(principal.getUserId(), reference);
        byte[] pdf = pdfGenerator.generateReceiptPdf(detail);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"NFP-Receipt-" + detail.reference() + ".pdf\"")
                .body(pdf);
    }
}
