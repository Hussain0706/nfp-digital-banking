package com.meridian.bank.analytics.controller;

import com.meridian.bank.analytics.dto.SpendingAnalyticsDtos.SpendingAnalyticsResponse;
import com.meridian.bank.analytics.service.SpendingAnalyticsService;
import com.meridian.bank.common.security.BankUserPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/analytics")
@PreAuthorize("hasRole('CUSTOMER')")
@Tag(name = "Spending Analytics", description = "Customer income vs expense trends, categories, and top payees")
public class SpendingAnalyticsController {

    private final SpendingAnalyticsService analyticsService;

    public SpendingAnalyticsController(SpendingAnalyticsService analyticsService) {
        this.analyticsService = analyticsService;
    }

    @GetMapping("/spending")
    @Operation(summary = "Get monthly income/expense trends, category breakdown, and top payees")
    public ResponseEntity<SpendingAnalyticsResponse> spending(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @RequestParam(defaultValue = "6") int months) {
        return ResponseEntity.ok(analyticsService.getSpendingAnalytics(principal.getUserId(), months));
    }
}
