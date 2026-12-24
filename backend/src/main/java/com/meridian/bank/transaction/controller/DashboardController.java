package com.meridian.bank.transaction.controller;

import com.meridian.bank.common.security.BankUserPrincipal;
import com.meridian.bank.transaction.dto.DashboardResponse;
import com.meridian.bank.transaction.service.DashboardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/dashboard")
@Tag(name = "Dashboard", description = "Customer passbook summary, recent transactions, and chart series")
public class DashboardController {

    private final DashboardService dashboardService;

    public DashboardController(DashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    @GetMapping
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Fetch customer dashboard summary")
    public ResponseEntity<DashboardResponse> getDashboard(
            @AuthenticationPrincipal BankUserPrincipal principal) {
        return ResponseEntity.ok(dashboardService.getCustomerDashboard(principal.getUserId()));
    }
}
