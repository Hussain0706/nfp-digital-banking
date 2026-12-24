package com.meridian.bank.statement.controller;

import com.meridian.bank.common.security.BankUserPrincipal;
import com.meridian.bank.statement.dto.StatementSummaryResponse;
import com.meridian.bank.statement.service.StatementPdfGenerator;
import com.meridian.bank.statement.service.StatementService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/v1/statements")
@Tag(name = "Statements", description = "Account statement summary preview and PDF letterhead downloads")
public class StatementController {

    private final StatementService statementService;
    private final StatementPdfGenerator pdfGenerator;

    public StatementController(StatementService statementService, StatementPdfGenerator pdfGenerator) {
        this.statementService = statementService;
        this.pdfGenerator = pdfGenerator;
    }

    @GetMapping("/summary")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Preview statement summary with opening/closing balances and ledger lines")
    public ResponseEntity<StatementSummaryResponse> summary(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @RequestParam(required = false) String accountPublicId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate) {
        return ResponseEntity.ok(statementService.buildStatementSummary(
                principal.getUserId(),
                accountPublicId,
                fromDate,
                toDate
        ));
    }

    @GetMapping(value = "/download", produces = MediaType.APPLICATION_PDF_VALUE)
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Download official PDF account statement for a date range")
    public ResponseEntity<byte[]> download(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @RequestParam(required = false) String accountPublicId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate) {
        StatementSummaryResponse summary = statementService.buildStatementSummary(
                principal.getUserId(),
                accountPublicId,
                fromDate,
                toDate
        );
        byte[] pdf = pdfGenerator.generateStatementPdf(summary);
        String filename = "NFP-Statement-" + summary.fromDate() + "-to-" + summary.toDate() + ".pdf";
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .body(pdf);
    }
}
