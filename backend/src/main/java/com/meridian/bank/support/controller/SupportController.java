package com.meridian.bank.support.controller;

import com.meridian.bank.common.security.BankUserPrincipal;
import com.meridian.bank.common.util.MaskingUtil;
import com.meridian.bank.support.dto.SupportDtos.AddTicketMessageRequest;
import com.meridian.bank.support.dto.SupportDtos.CreateTicketRequest;
import com.meridian.bank.support.dto.SupportDtos.TicketDetailResponse;
import com.meridian.bank.support.dto.SupportDtos.TicketSummaryResponse;
import com.meridian.bank.support.service.SupportTicketService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/support/tickets")
@Tag(name = "Support Tickets", description = "Customer and employee support ticket creation and message threads")
public class SupportController {

    private final SupportTicketService ticketService;

    public SupportController(SupportTicketService ticketService) {
        this.ticketService = ticketService;
    }

    @PostMapping
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Raise a new customer support ticket")
    public ResponseEntity<TicketDetailResponse> create(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @Valid @RequestBody CreateTicketRequest request,
            HttpServletRequest httpRequest) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ticketService.createTicket(
                principal.getUserId(),
                request,
                MaskingUtil.extractClientIp(httpRequest)
        ));
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('CUSTOMER', 'EMPLOYEE', 'ADMIN')")
    @Operation(summary = "List support tickets (customers see own tickets; staff see queue)")
    public ResponseEntity<Page<TicketSummaryResponse>> list(
            @AuthenticationPrincipal BankUserPrincipal principal,
            Authentication authentication,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "15") int size) {
        if (isStaff(authentication)) {
            return ResponseEntity.ok(ticketService.listStaffTickets(null, page, size));
        }
        return ResponseEntity.ok(ticketService.listCustomerTickets(principal.getUserId(), page, size));
    }

    @GetMapping("/{publicId}")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'EMPLOYEE', 'ADMIN')")
    @Operation(summary = "Get ticket details and message history")
    public ResponseEntity<TicketDetailResponse> detail(
            @AuthenticationPrincipal BankUserPrincipal principal,
            Authentication authentication,
            @PathVariable String publicId) {
        return ResponseEntity.ok(ticketService.getTicketDetail(
                principal.getUserId(),
                isStaff(authentication),
                publicId
        ));
    }

    @PostMapping("/{publicId}/messages")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'EMPLOYEE', 'ADMIN')")
    @Operation(summary = "Post a message reply to a support ticket")
    public ResponseEntity<TicketDetailResponse> addMessage(
            @AuthenticationPrincipal BankUserPrincipal principal,
            Authentication authentication,
            @PathVariable String publicId,
            @Valid @RequestBody AddTicketMessageRequest request,
            HttpServletRequest httpRequest) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ticketService.addMessage(
                principal.getUserId(),
                isStaff(authentication),
                publicId,
                request,
                MaskingUtil.extractClientIp(httpRequest)
        ));
    }

    private boolean isStaff(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_EMPLOYEE".equals(a.getAuthority()) || "ROLE_ADMIN".equals(a.getAuthority()));
    }
}
