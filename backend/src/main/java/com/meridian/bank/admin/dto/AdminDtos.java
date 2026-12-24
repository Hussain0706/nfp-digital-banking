package com.meridian.bank.admin.dto;

import com.meridian.bank.account.entity.AccountStatus;
import com.meridian.bank.account.entity.AccountType;
import com.meridian.bank.admin.entity.AuditOutcome;
import com.meridian.bank.auth.entity.KycStatus;
import com.meridian.bank.auth.entity.RoleName;
import com.meridian.bank.auth.entity.UserStatus;
import com.meridian.bank.fraud.entity.FraudAlertStatus;
import com.meridian.bank.transaction.entity.TransactionStatus;
import com.meridian.bank.transaction.entity.TransactionType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

public final class AdminDtos {

    private AdminDtos() {
    }

    public record DailyVolumePoint(
            String date,
            double deposits,
            double withdrawals,
            double transfers,
            long transactionCount
    ) {
    }

    public record FraudAlertItem(
            String publicId,
            String accountPublicId,
            String accountNumberMasked,
            String customerEmailMasked,
            String transactionReference,
            String transactionAmount,
            String ruleTriggered,
            int riskScore,
            FraudAlertStatus status,
            String reviewedByEmailMasked,
            String reviewNote,
            String reviewedAt,
            String createdAt
    ) {
    }

    public record AdminDashboardResponse(
            long totalUsers,
            long activeUsers,
            long disabledUsers,
            long totalSavingsAccounts,
            long activeSavingsAccounts,
            long frozenSavingsAccounts,
            long pendingKycCount,
            long pendingUnfreezeCount,
            long openTicketsCount,
            long openFraudAlertsCount,
            String totalCustomerDeposits,
            String completedVolumeLast24h,
            long completedCountLast24h,
            String totalCompletedVolume,
            List<DailyVolumePoint> dailyVolumeSeries,
            List<FraudAlertItem> recentOpenFraudAlerts
    ) {
    }

    public record AdminCustomerItem(
            String userPublicId,
            String firstName,
            String lastName,
            String emailMasked,
            String phoneMasked,
            KycStatus kycStatus,
            UserStatus userStatus,
            int accountCount,
            String totalBalance,
            String createdAt
    ) {
    }

    public record AdminTransactionItem(
            String publicId,
            String reference,
            TransactionType transactionType,
            TransactionStatus status,
            String amount,
            String fromAccountNumberMasked,
            String toAccountNumberMasked,
            String fromOwnerEmailMasked,
            String toOwnerEmailMasked,
            String description,
            String category,
            String failureCode,
            String createdAt,
            String completedAt
    ) {
    }

    public record AdminUserItem(
            String publicId,
            String email,
            UserStatus status,
            List<RoleName> roles,
            String lastLoginAt,
            String createdAt
    ) {
    }

    public record CreateEmployeeRequest(
            @NotBlank(message = "Email is required.")
            @Email(message = "Enter a valid email address.")
            String email,
            @NotBlank(message = "Password is required.")
            String password,
            RoleName role
    ) {
    }

    public record UpdateUserStatusRequest(
            @NotNull(message = "Target user status is required.")
            UserStatus status,
            @NotBlank(message = "A reason is required for user status changes.")
            @Size(min = 3, max = 500, message = "Reason must be between 3 and 500 characters.")
            String reason
    ) {
    }

    public record AuditLogItem(
            Long id,
            String actorEmail,
            String action,
            String entityType,
            String entityId,
            String ipAddress,
            String correlationId,
            AuditOutcome outcome,
            String reason,
            String details,
            String createdAt
    ) {
    }

    public record ReviewFraudAlertRequest(
            @NotNull(message = "Target alert status is required.")
            FraudAlertStatus status,
            @NotBlank(message = "A review note is required.")
            @Size(min = 3, max = 500, message = "Review note must be between 3 and 500 characters.")
            String reviewNote
    ) {
    }

    public record SystemSettingItem(
            String settingKey,
            String settingValue,
            String description,
            String updatedByEmail,
            String updatedAt
    ) {
    }

    public record SettingUpdateItem(
            @NotBlank(message = "Setting key is required.")
            String settingKey,
            @NotBlank(message = "Setting value is required.")
            @Size(max = 500, message = "Setting value cannot exceed 500 characters.")
            String settingValue
    ) {
    }

    public record UpdateSystemSettingsRequest(
            @NotEmpty(message = "At least one setting must be provided.")
            List<@Valid SettingUpdateItem> settings,
            @Size(max = 500, message = "Reason cannot exceed 500 characters.")
            String reason
    ) {
    }

    public record TypeBreakdownItem(
            TransactionType transactionType,
            long completedCount,
            String completedAmount
    ) {
    }

    public record FinancialSummaryResponse(
            String fromDate,
            String toDate,
            long totalCompletedTransactions,
            long totalFailedTransactions,
            String totalCompletedVolume,
            String totalDeposits,
            String totalWithdrawals,
            String totalInternalTransfers,
            String totalReversals,
            String netCashFlow,
            String totalCustomerDepositsBalance,
            List<TypeBreakdownItem> breakdownByType
    ) {
    }

    public record AccountBalanceMismatch(
            String accountPublicId,
            String accountNumberMasked,
            AccountType accountType,
            AccountStatus status,
            String storedBalance,
            String ledgerNetBalance,
            String difference
    ) {
    }

    public record ReconciliationResponse(
            boolean balanced,
            int checkedAccountCount,
            int mismatchedAccountCount,
            int unbalancedTransactionCount,
            String completedDebitsTotal,
            String completedCreditsTotal,
            String debitCreditDifference,
            String totalAllAccountBalances,
            List<AccountBalanceMismatch> accountMismatches,
            List<Long> unbalancedTransactionIds,
            String checkedAt
    ) {
    }

    public record CustomerLimitsResponse(
            String userPublicId,
            String customerEmail,
            String perTransferLimit,
            String dailyLimit,
            String monthlyLimit,
            boolean customOverride,
            String updatedAt
    ) {
    }

    public record UpdateCustomerLimitsRequest(
            @NotBlank(message = "Per-transfer limit is required.")
            @Pattern(regexp = "^\\d+(\\.\\d{1,2})?$", message = "Enter a valid positive amount.")
            String perTransferLimit,

            @NotBlank(message = "Daily limit is required.")
            @Pattern(regexp = "^\\d+(\\.\\d{1,2})?$", message = "Enter a valid positive amount.")
            String dailyLimit,

            @NotBlank(message = "Monthly limit is required.")
            @Pattern(regexp = "^\\d+(\\.\\d{1,2})?$", message = "Enter a valid positive amount.")
            String monthlyLimit,

            @Size(max = 500, message = "Reason cannot exceed 500 characters.")
            String reason
    ) {
    }
}
