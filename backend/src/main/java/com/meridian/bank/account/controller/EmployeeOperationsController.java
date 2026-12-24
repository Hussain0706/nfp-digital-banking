package com.meridian.bank.account.controller;

import com.meridian.bank.account.dto.AccountResponse;
import com.meridian.bank.account.dto.AccountStatusActionRequest;
import com.meridian.bank.account.dto.EmployeeCustomerSummaryResponse;
import com.meridian.bank.account.dto.UnfreezeRequestResponse;
import com.meridian.bank.account.entity.UnfreezeRequestStatus;
import com.meridian.bank.account.service.EmployeeAccountService;
import com.meridian.bank.common.security.BankUserPrincipal;
import com.meridian.bank.common.util.MaskingUtil;
import com.meridian.bank.support.dto.SupportDtos.TicketSummaryResponse;
import com.meridian.bank.support.dto.SupportDtos.UpdateTicketRequest;
import com.meridian.bank.support.entity.TicketStatus;
import com.meridian.bank.support.service.SupportTicketService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/employee")
@Tag(name = "Employee Portal", description = "Customer lookup, account freeze/unfreeze requests, and support ticket handling")
public class EmployeeOperationsController {

    private final EmployeeAccountService employeeAccountService;
    private final SupportTicketService supportTicketService;

    public EmployeeOperationsController(
            EmployeeAccountService employeeAccountService,
            SupportTicketService supportTicketService) {
        this.employeeAccountService = employeeAccountService;
        this.supportTicketService = supportTicketService;
    }

    @GetMapping("/customers")
    @PreAuthorize("hasAnyRole('EMPLOYEE', 'ADMIN')")
    @Operation(summary = "Search and list customers with masked PII")
    public ResponseEntity<Page<EmployeeCustomerSummaryResponse>> customers(
            @RequestParam(required = false) String query,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "15") int size) {
        return ResponseEntity.ok(employeeAccountService.searchCustomers(query, page, size));
    }

    @GetMapping("/customers/{publicId}")
    @PreAuthorize("hasAnyRole('EMPLOYEE', 'ADMIN')")
    @Operation(summary = "Inspect customer profile, masked PII, and account status history")
    public ResponseEntity<EmployeeCustomerSummaryResponse.CustomerDetailResponse> customerDetail(
            @PathVariable String publicId) {
        return ResponseEntity.ok(employeeAccountService.getCustomerDetail(publicId));
    }

    @PatchMapping("/accounts/{publicId}/freeze")
    @PreAuthorize("hasAnyRole('EMPLOYEE', 'ADMIN')")
    @Operation(summary = "Freeze an active customer savings account with mandatory reason")
    public ResponseEntity<AccountResponse> freezeAccount(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @PathVariable String publicId,
            @Valid @RequestBody AccountStatusActionRequest request,
            HttpServletRequest httpRequest) {
        return ResponseEntity.ok(employeeAccountService.freezeAccount(
                principal.getUserId(),
                publicId,
                request,
                MaskingUtil.extractClientIp(httpRequest)
        ));
    }

    @PostMapping("/accounts/{publicId}/unfreeze-requests")
    @PreAuthorize("hasAnyRole('EMPLOYEE', 'ADMIN')")
    @Operation(summary = "Submit a maker-checker unfreeze request for admin approval")
    public ResponseEntity<UnfreezeRequestResponse> createUnfreezeRequest(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @PathVariable String publicId,
            @Valid @RequestBody AccountStatusActionRequest request,
            HttpServletRequest httpRequest) {
        return ResponseEntity.status(HttpStatus.CREATED).body(employeeAccountService.requestUnfreeze(
                principal.getUserId(),
                publicId,
                request,
                MaskingUtil.extractClientIp(httpRequest)
        ));
    }

    @GetMapping("/unfreeze-requests")
    @PreAuthorize("hasAnyRole('EMPLOYEE', 'ADMIN')")
    @Operation(summary = "List submitted unfreeze requests")
    public ResponseEntity<Page<UnfreezeRequestResponse>> listUnfreezeRequests(
            @RequestParam(required = false) UnfreezeRequestStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(employeeAccountService.listUnfreezeRequests(status, page, size));
    }

    @GetMapping("/tickets")
    @PreAuthorize("hasAnyRole('EMPLOYEE', 'ADMIN')")
    @Operation(summary = "List support tickets inbox filtered optionally by status")
    public ResponseEntity<Page<TicketSummaryResponse>> listTickets(
            @RequestParam(required = false) TicketStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "15") int size) {
        return ResponseEntity.ok(supportTicketService.listStaffTickets(status, page, size));
    }

    @PatchMapping("/tickets/{publicId}")
    @PreAuthorize("hasAnyRole('EMPLOYEE', 'ADMIN')")
    @Operation(summary = "Assign or update status/priority of a customer support ticket")
    public ResponseEntity<TicketSummaryResponse> updateTicket(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @PathVariable String publicId,
            @Valid @RequestBody UpdateTicketRequest request,
            HttpServletRequest httpRequest) {
        return ResponseEntity.ok(supportTicketService.updateTicketAsStaff(
                principal.getUserId(),
                publicId,
                request,
                MaskingUtil.extractClientIp(httpRequest)
        ));
    }
}
