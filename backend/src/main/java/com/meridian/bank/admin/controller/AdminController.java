package com.meridian.bank.admin.controller;

import com.meridian.bank.admin.dto.AdminDtos.AdminCustomerItem;
import com.meridian.bank.admin.dto.AdminDtos.AdminDashboardResponse;
import com.meridian.bank.admin.dto.AdminDtos.AdminTransactionItem;
import com.meridian.bank.admin.dto.AdminDtos.AdminUserItem;
import com.meridian.bank.admin.dto.AdminDtos.AuditLogItem;
import com.meridian.bank.admin.dto.AdminDtos.CreateEmployeeRequest;
import com.meridian.bank.admin.dto.AdminDtos.CustomerLimitsResponse;
import com.meridian.bank.admin.dto.AdminDtos.FinancialSummaryResponse;
import com.meridian.bank.admin.dto.AdminDtos.FraudAlertItem;
import com.meridian.bank.admin.dto.AdminDtos.ReconciliationResponse;
import com.meridian.bank.admin.dto.AdminDtos.ReviewFraudAlertRequest;
import com.meridian.bank.admin.dto.AdminDtos.SystemSettingItem;
import com.meridian.bank.admin.dto.AdminDtos.UpdateCustomerLimitsRequest;
import com.meridian.bank.admin.dto.AdminDtos.UpdateSystemSettingsRequest;
import com.meridian.bank.admin.dto.AdminDtos.UpdateUserStatusRequest;
import com.meridian.bank.admin.entity.AuditOutcome;
import com.meridian.bank.admin.service.AdminService;
import com.meridian.bank.admin.service.ReconciliationService;
import com.meridian.bank.auth.entity.RoleName;
import com.meridian.bank.auth.entity.UserStatus;
import com.meridian.bank.common.security.BankUserPrincipal;
import com.meridian.bank.common.util.MaskingUtil;
import com.meridian.bank.fraud.entity.FraudAlertStatus;
import com.meridian.bank.transaction.entity.TransactionStatus;
import com.meridian.bank.transaction.entity.TransactionType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Admin", description = "Administrative operations, audit logs, system settings, and ledger reconciliation (ADMIN role required)")
public class AdminController {

    private final AdminService adminService;
    private final ReconciliationService reconciliationService;

    public AdminController(AdminService adminService, ReconciliationService reconciliationService) {
        this.adminService = adminService;
        this.reconciliationService = reconciliationService;
    }

    @GetMapping("/ping")
    @Operation(summary = "Verify ADMIN role access")
    public Map<String, Object> ping() {
        return Map.of(
                "status", "OK",
                "role", "ADMIN",
                "timestamp", Instant.now().toString()
        );
    }

    @GetMapping("/dashboard")
    @Operation(summary = "Admin executive dashboard totals, 14-day transaction volume series, and open fraud alerts")
    public ResponseEntity<AdminDashboardResponse> dashboard() {
        return ResponseEntity.ok(adminService.getDashboard());
    }

    @GetMapping("/customers")
    @Operation(summary = "Search and monitor customer profiles and savings balances")
    public ResponseEntity<Page<AdminCustomerItem>> listCustomers(
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(adminService.listCustomers(q, page, size));
    }

    @GetMapping("/transactions")
    @Operation(summary = "Search and monitor platform-wide transactions")
    public ResponseEntity<Page<AdminTransactionItem>> listTransactions(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) TransactionType type,
            @RequestParam(required = false) TransactionStatus status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(adminService.listTransactions(q, type, status, fromDate, toDate, page, size));
    }

    @GetMapping("/users")
    @Operation(summary = "List and filter users across all roles")
    public ResponseEntity<Page<AdminUserItem>> listUsers(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) RoleName role,
            @RequestParam(required = false) UserStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(adminService.listUsers(q, role, status, page, size));
    }

    @PostMapping("/employees")
    @Operation(summary = "Provision a new EMPLOYEE or ADMIN account")
    public ResponseEntity<AdminUserItem> createEmployee(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @Valid @RequestBody CreateEmployeeRequest request,
            HttpServletRequest httpRequest) {
        AdminUserItem created = adminService.createEmployee(
                principal.getUserId(),
                request,
                MaskingUtil.extractClientIp(httpRequest)
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PatchMapping("/users/{publicId}/status")
    @Operation(summary = "Enable or disable a user account (prevents self-disable)")
    public ResponseEntity<AdminUserItem> updateUserStatus(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @PathVariable String publicId,
            @Valid @RequestBody UpdateUserStatusRequest request,
            HttpServletRequest httpRequest) {
        return ResponseEntity.ok(adminService.updateUserStatus(
                principal.getUserId(),
                publicId,
                request,
                MaskingUtil.extractClientIp(httpRequest)
        ));
    }

    @GetMapping("/audit-logs")
    @Operation(summary = "Search and filter immutable security and administrative audit logs")
    public ResponseEntity<Page<AuditLogItem>> searchAuditLogs(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String entityType,
            @RequestParam(required = false) AuditOutcome outcome,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(adminService.searchAuditLogs(q, action, entityType, outcome, fromDate, toDate, page, size));
    }

    @GetMapping("/fraud-alerts")
    @Operation(summary = "List simulated fraud alerts with optional status filter")
    public ResponseEntity<Page<FraudAlertItem>> listFraudAlerts(
            @RequestParam(required = false) FraudAlertStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(adminService.listFraudAlerts(status, page, size));
    }

    @PatchMapping("/fraud-alerts/{publicId}")
    @Operation(summary = "Review and update a fraud alert disposition")
    public ResponseEntity<FraudAlertItem> reviewFraudAlert(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @PathVariable String publicId,
            @Valid @RequestBody ReviewFraudAlertRequest request,
            HttpServletRequest httpRequest) {
        return ResponseEntity.ok(adminService.reviewFraudAlert(
                principal.getUserId(),
                publicId,
                request,
                MaskingUtil.extractClientIp(httpRequest)
        ));
    }

    @GetMapping("/settings")
    @Operation(summary = "Fetch all configurable system settings")
    public ResponseEntity<List<SystemSettingItem>> listSettings() {
        return ResponseEntity.ok(adminService.listSettings());
    }

    @PutMapping("/settings")
    @Operation(summary = "Update one or more system settings (audited with old and new values)")
    public ResponseEntity<List<SystemSettingItem>> updateSettings(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @Valid @RequestBody UpdateSystemSettingsRequest request,
            HttpServletRequest httpRequest) {
        return ResponseEntity.ok(adminService.updateSettings(
                principal.getUserId(),
                request,
                MaskingUtil.extractClientIp(httpRequest)
        ));
    }

    @GetMapping("/reports/summary")
    @Operation(summary = "Generate financial volume summary for a date range")
    public ResponseEntity<FinancialSummaryResponse> financialSummary(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate) {
        return ResponseEntity.ok(adminService.getFinancialSummary(fromDate, toDate));
    }

    @GetMapping(value = "/reports/summary/csv", produces = "text/csv")
    @Operation(summary = "Download financial volume summary report as CSV")
    public ResponseEntity<byte[]> financialSummaryCsv(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate) {
        byte[] csv = adminService.exportFinancialSummaryCsv(fromDate, toDate);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"nfp-financial-summary.csv\"")
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(csv);
    }

    @GetMapping("/reconciliation")
    @Operation(summary = "Verify double-entry ledger balance invariants across all accounts and completed transactions")
    public ResponseEntity<ReconciliationResponse> reconciliation() {
        return ResponseEntity.ok(reconciliationService.runReconciliation());
    }

    @GetMapping("/users/{publicId}/limits")
    @Operation(summary = "View effective and custom per-customer transfer limits")
    public ResponseEntity<CustomerLimitsResponse> getCustomerLimits(@PathVariable String publicId) {
        return ResponseEntity.ok(adminService.getCustomerLimits(publicId));
    }

    @PutMapping("/users/{publicId}/limits")
    @Operation(summary = "Set custom per-transfer, daily, and monthly limits for a customer")
    public ResponseEntity<CustomerLimitsResponse> updateCustomerLimits(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @PathVariable String publicId,
            @Valid @RequestBody UpdateCustomerLimitsRequest request,
            HttpServletRequest httpRequest) {
        return ResponseEntity.ok(adminService.updateCustomerLimits(
                principal.getUserId(),
                publicId,
                request,
                MaskingUtil.extractClientIp(httpRequest)
        ));
    }

    @DeleteMapping("/users/{publicId}/limits")
    @Operation(summary = "Reset customer transfer limits back to global bank defaults")
    public ResponseEntity<CustomerLimitsResponse> resetCustomerLimits(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @PathVariable String publicId,
            HttpServletRequest httpRequest) {
        return ResponseEntity.ok(adminService.resetCustomerLimits(
                principal.getUserId(),
                publicId,
                MaskingUtil.extractClientIp(httpRequest)
        ));
    }
}
