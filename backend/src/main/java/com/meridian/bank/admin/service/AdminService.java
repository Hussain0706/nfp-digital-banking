package com.meridian.bank.admin.service;

import com.meridian.bank.account.entity.Account;
import com.meridian.bank.account.entity.AccountStatus;
import com.meridian.bank.account.entity.AccountType;
import com.meridian.bank.account.entity.KycReviewStatus;
import com.meridian.bank.account.entity.UnfreezeRequestStatus;
import com.meridian.bank.account.repository.AccountRepository;
import com.meridian.bank.account.repository.AccountUnfreezeRequestRepository;
import com.meridian.bank.account.repository.KycDocumentRepository;
import com.meridian.bank.admin.dto.AdminDtos.AdminCustomerItem;
import com.meridian.bank.admin.dto.AdminDtos.AdminDashboardResponse;
import com.meridian.bank.admin.dto.AdminDtos.AdminTransactionItem;
import com.meridian.bank.admin.dto.AdminDtos.AdminUserItem;
import com.meridian.bank.admin.dto.AdminDtos.AuditLogItem;
import com.meridian.bank.admin.dto.AdminDtos.CreateEmployeeRequest;
import com.meridian.bank.admin.dto.AdminDtos.CustomerLimitsResponse;
import com.meridian.bank.admin.dto.AdminDtos.DailyVolumePoint;
import com.meridian.bank.admin.dto.AdminDtos.FinancialSummaryResponse;
import com.meridian.bank.admin.dto.AdminDtos.FraudAlertItem;
import com.meridian.bank.admin.dto.AdminDtos.ReviewFraudAlertRequest;
import com.meridian.bank.admin.dto.AdminDtos.SettingUpdateItem;
import com.meridian.bank.admin.dto.AdminDtos.SystemSettingItem;
import com.meridian.bank.admin.dto.AdminDtos.TypeBreakdownItem;
import com.meridian.bank.admin.dto.AdminDtos.UpdateCustomerLimitsRequest;
import com.meridian.bank.admin.dto.AdminDtos.UpdateSystemSettingsRequest;
import com.meridian.bank.admin.dto.AdminDtos.UpdateUserStatusRequest;
import com.meridian.bank.admin.entity.AuditLog;
import com.meridian.bank.admin.entity.AuditOutcome;
import com.meridian.bank.admin.entity.SystemSetting;
import com.meridian.bank.admin.repository.AuditLogRepository;
import com.meridian.bank.admin.repository.SystemSettingRepository;
import com.meridian.bank.auth.entity.CustomerProfile;
import com.meridian.bank.auth.entity.Role;
import com.meridian.bank.auth.entity.RoleName;
import com.meridian.bank.auth.entity.User;
import com.meridian.bank.auth.entity.UserStatus;
import com.meridian.bank.auth.repository.CustomerProfileRepository;
import com.meridian.bank.auth.repository.RefreshTokenRepository;
import com.meridian.bank.auth.repository.RoleRepository;
import com.meridian.bank.auth.repository.UserRepository;
import com.meridian.bank.auth.service.PasswordPolicyValidator;
import com.meridian.bank.common.exception.BankException;
import com.meridian.bank.common.exception.ErrorCode;
import com.meridian.bank.common.util.MaskingUtil;
import com.meridian.bank.common.util.MoneyUtil;
import com.meridian.bank.fraud.entity.FraudAlert;
import com.meridian.bank.fraud.entity.FraudAlertStatus;
import com.meridian.bank.fraud.repository.FraudAlertRepository;
import com.meridian.bank.support.entity.TicketStatus;
import com.meridian.bank.support.repository.SupportTicketRepository;
import com.meridian.bank.transaction.entity.Transaction;
import com.meridian.bank.transaction.entity.TransactionStatus;
import com.meridian.bank.transaction.entity.TransactionType;
import com.meridian.bank.transaction.repository.TransactionRepository;
import com.meridian.bank.transfer.entity.TransactionLimit;
import com.meridian.bank.transfer.repository.TransactionLimitRepository;
import com.meridian.bank.transfer.service.TransferLimitService;
import com.meridian.bank.transfer.service.TransferLimitService.EffectiveLimits;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class AdminService {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final int DEFAULT_MAX_PAGE_SIZE = 50;

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final CustomerProfileRepository customerProfileRepository;
    private final AccountRepository accountRepository;
    private final KycDocumentRepository kycDocumentRepository;
    private final AccountUnfreezeRequestRepository unfreezeRequestRepository;
    private final SupportTicketRepository supportTicketRepository;
    private final FraudAlertRepository fraudAlertRepository;
    private final TransactionRepository transactionRepository;
    private final AuditLogRepository auditLogRepository;
    private final SystemSettingRepository systemSettingRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final TransactionLimitRepository transactionLimitRepository;
    private final TransferLimitService transferLimitService;
    private final PasswordPolicyValidator passwordPolicyValidator;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;

    public AdminService(
            UserRepository userRepository,
            RoleRepository roleRepository,
            CustomerProfileRepository customerProfileRepository,
            AccountRepository accountRepository,
            KycDocumentRepository kycDocumentRepository,
            AccountUnfreezeRequestRepository unfreezeRequestRepository,
            SupportTicketRepository supportTicketRepository,
            FraudAlertRepository fraudAlertRepository,
            TransactionRepository transactionRepository,
            AuditLogRepository auditLogRepository,
            SystemSettingRepository systemSettingRepository,
            RefreshTokenRepository refreshTokenRepository,
            TransactionLimitRepository transactionLimitRepository,
            TransferLimitService transferLimitService,
            PasswordPolicyValidator passwordPolicyValidator,
            PasswordEncoder passwordEncoder,
            AuditService auditService) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.customerProfileRepository = customerProfileRepository;
        this.accountRepository = accountRepository;
        this.kycDocumentRepository = kycDocumentRepository;
        this.unfreezeRequestRepository = unfreezeRequestRepository;
        this.supportTicketRepository = supportTicketRepository;
        this.fraudAlertRepository = fraudAlertRepository;
        this.transactionRepository = transactionRepository;
        this.auditLogRepository = auditLogRepository;
        this.systemSettingRepository = systemSettingRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.transactionLimitRepository = transactionLimitRepository;
        this.transferLimitService = transferLimitService;
        this.passwordPolicyValidator = passwordPolicyValidator;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public AdminDashboardResponse getDashboard() {
        long totalUsers = userRepository.countByDeletedFalse();
        long activeUsers = userRepository.countByStatusAndDeletedFalse(UserStatus.ACTIVE);
        long disabledUsers = userRepository.countByStatusAndDeletedFalse(UserStatus.DISABLED);

        long totalSavings = accountRepository.countByAccountType(AccountType.SAVINGS);
        long activeSavings = accountRepository.countByAccountTypeAndStatus(AccountType.SAVINGS, AccountStatus.ACTIVE);
        long frozenSavings = accountRepository.countByAccountTypeAndStatus(AccountType.SAVINGS, AccountStatus.FROZEN);
        BigDecimal totalCustomerDeposits = MoneyUtil.scale(accountRepository.sumBalanceByAccountType(AccountType.SAVINGS));

        long pendingKyc = kycDocumentRepository.countByStatus(KycReviewStatus.PENDING);
        long pendingUnfreeze = unfreezeRequestRepository.countByStatus(UnfreezeRequestStatus.PENDING);
        long openTickets = supportTicketRepository.countByStatusIn(List.of(TicketStatus.OPEN, TicketStatus.IN_PROGRESS));
        long openFraudAlerts = fraudAlertRepository.countByStatus(FraudAlertStatus.OPEN);

        BigDecimal totalCompletedVolume = MoneyUtil.scale(transactionRepository.sumAllCompletedAmounts());

        Instant now = Instant.now();
        Instant last24hStart = now.minus(24, ChronoUnit.HOURS);
        List<Transaction> last24hTransactions = transactionRepository.findAllCreatedInRange(last24hStart, now.plusSeconds(1));
        BigDecimal volume24h = BigDecimal.ZERO;
        long count24h = 0;
        for (Transaction tx : last24hTransactions) {
            if (tx.getStatus() == TransactionStatus.COMPLETED) {
                volume24h = volume24h.add(tx.getAmount());
                count24h++;
            }
        }

        LocalDate todayIst = LocalDate.now(IST);
        LocalDate startDate = todayIst.minusDays(13);
        Instant seriesStart = startDate.atStartOfDay(IST).toInstant();
        Instant seriesEnd = todayIst.plusDays(1).atStartOfDay(IST).toInstant();
        List<Transaction> seriesTransactions = transactionRepository.findAllCreatedInRange(seriesStart, seriesEnd);

        Map<LocalDate, DailyAccumulator> byDay = new LinkedHashMap<>();
        for (int i = 0; i < 14; i++) {
            byDay.put(startDate.plusDays(i), new DailyAccumulator());
        }
        for (Transaction tx : seriesTransactions) {
            if (tx.getStatus() != TransactionStatus.COMPLETED) {
                continue;
            }
            LocalDate day = tx.getCreatedAt().atZone(IST).toLocalDate();
            DailyAccumulator acc = byDay.get(day);
            if (acc == null) {
                continue;
            }
            acc.count++;
            switch (tx.getTransactionType()) {
                case DEPOSIT -> acc.deposits = acc.deposits.add(tx.getAmount());
                case WITHDRAWAL -> acc.withdrawals = acc.withdrawals.add(tx.getAmount());
                case INTERNAL_TRANSFER -> acc.transfers = acc.transfers.add(tx.getAmount());
                case REVERSAL -> {
                }
            }
        }

        List<DailyVolumePoint> dailySeries = byDay.entrySet().stream()
                .map(e -> new DailyVolumePoint(
                        e.getKey().toString(),
                        e.getValue().deposits.doubleValue(),
                        e.getValue().withdrawals.doubleValue(),
                        e.getValue().transfers.doubleValue(),
                        e.getValue().count
                ))
                .toList();

        List<FraudAlertItem> recentOpenAlerts = fraudAlertRepository
                .findByStatusOrderByCreatedAtDesc(FraudAlertStatus.OPEN, PageRequest.of(0, 5))
                .getContent()
                .stream()
                .map(this::toFraudAlertItem)
                .toList();

        return new AdminDashboardResponse(
                totalUsers,
                activeUsers,
                disabledUsers,
                totalSavings,
                activeSavings,
                frozenSavings,
                pendingKyc,
                pendingUnfreeze,
                openTickets,
                openFraudAlerts,
                MoneyUtil.format(totalCustomerDeposits),
                MoneyUtil.format(MoneyUtil.scale(volume24h)),
                count24h,
                MoneyUtil.format(totalCompletedVolume),
                dailySeries,
                recentOpenAlerts
        );
    }

    @Transactional(readOnly = true)
    public Page<AdminCustomerItem> listCustomers(String query, int page, int size) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0), clampSize(size));
        Page<CustomerProfile> profiles = customerProfileRepository.searchCustomers(
                query != null ? query.trim() : "",
                pageable
        );
        List<Long> userIds = profiles.getContent().stream().map(p -> p.getUser().getId()).toList();
        Map<Long, List<Account>> accountsByUser = userIds.isEmpty()
                ? Map.of()
                : accountRepository.findByUserIdIn(userIds).stream()
                        .collect(Collectors.groupingBy(a -> a.getUser().getId()));

        return profiles.map(p -> {
            List<Account> userAccounts = accountsByUser.getOrDefault(p.getUser().getId(), List.of());
            BigDecimal totalBal = userAccounts.stream()
                    .map(Account::getBalance)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            return new AdminCustomerItem(
                    p.getUser().getPublicId(),
                    p.getFirstName(),
                    p.getLastName(),
                    MaskingUtil.maskEmail(p.getUser().getEmail()),
                    MaskingUtil.maskPhone(p.getPhone()),
                    p.getKycStatus(),
                    p.getUser().getStatus(),
                    userAccounts.size(),
                    MoneyUtil.format(MoneyUtil.scale(totalBal)),
                    p.getCreatedAt().toString()
            );
        });
    }

    @Transactional(readOnly = true)
    public Page<AdminTransactionItem> listTransactions(
            String query,
            TransactionType type,
            TransactionStatus status,
            LocalDate fromDate,
            LocalDate toDate,
            int page,
            int size) {
        PageRequest pageable = PageRequest.of(
                Math.max(page, 0),
                clampSize(size),
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"))
        );

        Specification<Transaction> spec = (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (query != null && !query.isBlank()) {
                String pattern = "%" + query.trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("reference")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("description"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("category"), "")), pattern)
                ));
            }
            if (type != null) {
                predicates.add(cb.equal(root.get("transactionType"), type));
            }
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (fromDate != null) {
                Instant fromInstant = fromDate.atStartOfDay(IST).toInstant();
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), fromInstant));
            }
            if (toDate != null) {
                Instant toExclusive = toDate.plusDays(1).atStartOfDay(IST).toInstant();
                predicates.add(cb.lessThan(root.get("createdAt"), toExclusive));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        return transactionRepository.findAll(spec, pageable).map(this::toAdminTransactionItem);
    }

    @Transactional(readOnly = true)
    public Page<AdminUserItem> listUsers(String query, RoleName role, UserStatus status, int page, int size) {
        PageRequest pageable = PageRequest.of(
                Math.max(page, 0),
                clampSize(size),
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"))
        );

        Specification<User> spec = (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.isFalse(root.get("deleted")));
            if (query != null && !query.isBlank()) {
                String pattern = "%" + query.trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.like(cb.lower(root.get("email")), pattern));
            }
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (role != null) {
                cq.distinct(true);
                Join<User, Role> rolesJoin = root.join("roles", JoinType.INNER);
                predicates.add(cb.equal(rolesJoin.get("name"), role));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        return userRepository.findAll(spec, pageable).map(this::toAdminUserItem);
    }

    @Transactional
    public AdminUserItem createEmployee(Long adminUserId, CreateEmployeeRequest request, String ipAddress) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        RoleName targetRoleName = request.role() != null ? request.role() : RoleName.EMPLOYEE;
        if (targetRoleName == RoleName.CUSTOMER) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.VALIDATION_ERROR,
                    "Use public registration to create customer accounts. Only EMPLOYEE or ADMIN roles are allowed here."
            );
        }
        if (userRepository.existsByEmailIgnoreCase(email)) {
            auditService.record(
                    adminUserId,
                    "ADMIN_EMPLOYEE_CREATE_FAILED",
                    "USER",
                    email,
                    ipAddress,
                    AuditOutcome.FAILURE,
                    "Email already registered",
                    null
            );
            throw new BankException(
                    HttpStatus.CONFLICT,
                    ErrorCode.EMAIL_ALREADY_REGISTERED,
                    "An account with this email already exists."
            );
        }

        passwordPolicyValidator.validate(request.password(), email);

        Role role = roleRepository.findByName(targetRoleName)
                .orElseThrow(() -> new BankException(
                        HttpStatus.INTERNAL_SERVER_ERROR,
                        ErrorCode.INTERNAL_ERROR,
                        "Role " + targetRoleName + " is not configured."
                ));

        User staff = new User(email, passwordEncoder.encode(request.password()));
        staff.setStatus(UserStatus.ACTIVE);
        staff.addRole(role);
        staff = userRepository.save(staff);

        auditService.record(
                adminUserId,
                "ADMIN_EMPLOYEE_CREATED",
                "USER",
                staff.getPublicId(),
                ipAddress,
                AuditOutcome.SUCCESS,
                "Staff account provisioned with role " + targetRoleName.name(),
                "email=" + email + ",role=" + targetRoleName.name()
        );

        return toAdminUserItem(staff);
    }

    @Transactional
    public AdminUserItem updateUserStatus(
            Long adminUserId,
            String targetPublicId,
            UpdateUserStatusRequest request,
            String ipAddress) {
        User target = userRepository.findByPublicIdAndDeletedFalse(targetPublicId)
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "User not found."
                ));

        if (request.status() == UserStatus.PENDING_VERIFICATION) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.VALIDATION_ERROR,
                    "Admin status updates only allow ACTIVE or DISABLED."
            );
        }

        if (target.getId().equals(adminUserId) && request.status() == UserStatus.DISABLED) {
            auditService.record(
                    adminUserId,
                    "ADMIN_USER_DISABLE_DENIED",
                    "USER",
                    target.getPublicId(),
                    ipAddress,
                    AuditOutcome.FAILURE,
                    "Administrator attempted to disable own account",
                    null
            );
            throw new BankException(
                    HttpStatus.CONFLICT,
                    ErrorCode.CONFLICT,
                    "You cannot disable your own administrator account."
            );
        }

        UserStatus previous = target.getStatus();
        target.setStatus(request.status());
        if (request.status() == UserStatus.ACTIVE) {
            target.setLockedUntil(null);
            target.setFailedLoginAttempts(0);
        } else if (request.status() == UserStatus.DISABLED) {
            refreshTokenRepository.revokeAllForUser(target.getId());
        }
        target = userRepository.save(target);

        auditService.record(
                adminUserId,
                "ADMIN_USER_STATUS_UPDATED",
                "USER",
                target.getPublicId(),
                ipAddress,
                AuditOutcome.SUCCESS,
                request.reason().trim(),
                "previous=" + previous.name() + ",new=" + request.status().name()
        );

        return toAdminUserItem(target);
    }

    @Transactional(readOnly = true)
    public Page<AuditLogItem> searchAuditLogs(
            String query,
            String action,
            String entityType,
            AuditOutcome outcome,
            LocalDate fromDate,
            LocalDate toDate,
            int page,
            int size) {
        PageRequest pageable = PageRequest.of(
                Math.max(page, 0),
                clampSize(size),
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"))
        );

        Specification<AuditLog> spec = (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (query != null && !query.isBlank()) {
                String pattern = "%" + query.trim().toLowerCase(Locale.ROOT) + "%";
                Join<AuditLog, User> actorJoin = root.join("actor", JoinType.LEFT);
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("action")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("entityType"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("entityId"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("reason"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("details"), "")), pattern),
                        cb.like(cb.lower(cb.coalesce(actorJoin.get("email"), "")), pattern)
                ));
            }
            if (action != null && !action.isBlank()) {
                predicates.add(cb.equal(cb.upper(root.get("action")), action.trim().toUpperCase(Locale.ROOT)));
            }
            if (entityType != null && !entityType.isBlank()) {
                predicates.add(cb.equal(cb.upper(root.get("entityType")), entityType.trim().toUpperCase(Locale.ROOT)));
            }
            if (outcome != null) {
                predicates.add(cb.equal(root.get("outcome"), outcome));
            }
            if (fromDate != null) {
                Instant fromInstant = fromDate.atStartOfDay(IST).toInstant();
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), fromInstant));
            }
            if (toDate != null) {
                Instant toExclusive = toDate.plusDays(1).atStartOfDay(IST).toInstant();
                predicates.add(cb.lessThan(root.get("createdAt"), toExclusive));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        return auditLogRepository.findAll(spec, pageable).map(log -> new AuditLogItem(
                log.getId(),
                log.getActor() != null ? log.getActor().getEmail() : "SYSTEM",
                log.getAction(),
                log.getEntityType(),
                log.getEntityId(),
                log.getIpAddress(),
                log.getCorrelationId(),
                log.getOutcome(),
                log.getReason(),
                log.getDetails(),
                log.getCreatedAt().toString()
        ));
    }

    @Transactional(readOnly = true)
    public Page<FraudAlertItem> listFraudAlerts(FraudAlertStatus status, int page, int size) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0), clampSize(size));
        Page<FraudAlert> alerts = status != null
                ? fraudAlertRepository.findByStatusOrderByCreatedAtDesc(status, pageable)
                : fraudAlertRepository.findAllByOrderByCreatedAtDesc(pageable);
        return alerts.map(this::toFraudAlertItem);
    }

    @Transactional
    public FraudAlertItem reviewFraudAlert(
            Long adminUserId,
            String alertPublicId,
            ReviewFraudAlertRequest request,
            String ipAddress) {
        if (request.status() == FraudAlertStatus.OPEN) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.VALIDATION_ERROR,
                    "Review decision must be UNDER_REVIEW, CONFIRMED_FRAUD, or DISMISSED."
            );
        }

        FraudAlert alert = fraudAlertRepository.findDetailedByPublicId(alertPublicId)
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Fraud alert not found."
                ));

        User reviewer = userRepository.findById(adminUserId)
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Reviewer not found."
                ));

        FraudAlertStatus previous = alert.getStatus();
        alert.review(request.status(), reviewer, request.reviewNote().trim());
        alert = fraudAlertRepository.save(alert);

        auditService.record(
                adminUserId,
                "ADMIN_FRAUD_ALERT_REVIEWED",
                "FRAUD_ALERT",
                alert.getPublicId(),
                ipAddress,
                AuditOutcome.SUCCESS,
                request.reviewNote().trim(),
                "rule=" + alert.getRuleTriggered()
                        + ",previous=" + previous.name()
                        + ",new=" + request.status().name()
        );

        return toFraudAlertItem(alert);
    }

    @Transactional(readOnly = true)
    public List<SystemSettingItem> listSettings() {
        return systemSettingRepository.findAll().stream()
                .sorted(Comparator.comparing(SystemSetting::getSettingKey))
                .map(this::toSystemSettingItem)
                .toList();
    }

    @Transactional
    public List<SystemSettingItem> updateSettings(
            Long adminUserId,
            UpdateSystemSettingsRequest request,
            String ipAddress) {
        User admin = userRepository.findById(adminUserId)
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Admin user not found."
                ));

        String reason = request.reason() != null && !request.reason().isBlank()
                ? request.reason().trim()
                : "Administrator updated system setting";

        for (SettingUpdateItem item : request.settings()) {
            String key = item.settingKey().trim().toUpperCase(Locale.ROOT);
            String newValue = item.settingValue().trim();
            SystemSetting setting = systemSettingRepository.findBySettingKey(key)
                    .orElseThrow(() -> new BankException(
                            HttpStatus.NOT_FOUND,
                            ErrorCode.RESOURCE_NOT_FOUND,
                            "System setting not found: " + key
                    ));

            validateSettingValue(key, newValue);

            String oldValue = setting.getSettingValue();
            if (!oldValue.equals(newValue)) {
                setting.setSettingValue(newValue);
                setting.setUpdatedBy(admin);
                systemSettingRepository.save(setting);

                auditService.record(
                        adminUserId,
                        "ADMIN_SETTING_UPDATED",
                        "SYSTEM_SETTING",
                        key,
                        ipAddress,
                        AuditOutcome.SUCCESS,
                        reason,
                        "old=" + oldValue + ",new=" + newValue
                );
            }
        }

        return listSettings();
    }

    @Transactional(readOnly = true)
    public FinancialSummaryResponse getFinancialSummary(LocalDate fromDate, LocalDate toDate) {
        LocalDate effectiveTo = toDate != null ? toDate : LocalDate.now(IST);
        LocalDate effectiveFrom = fromDate != null ? fromDate : effectiveTo.minusDays(29);
        if (effectiveFrom.isAfter(effectiveTo)) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.VALIDATION_ERROR,
                    "fromDate cannot be after toDate."
            );
        }

        Instant fromInstant = effectiveFrom.atStartOfDay(IST).toInstant();
        Instant toExclusive = effectiveTo.plusDays(1).atStartOfDay(IST).toInstant();
        List<Transaction> transactions = transactionRepository.findAllCreatedInRange(fromInstant, toExclusive);

        Map<TransactionType, TypeAccumulator> byType = new EnumMap<>(TransactionType.class);
        for (TransactionType t : TransactionType.values()) {
            byType.put(t, new TypeAccumulator());
        }

        long completedCount = 0;
        long failedCount = 0;
        BigDecimal completedVolume = BigDecimal.ZERO;

        for (Transaction tx : transactions) {
            if (tx.getStatus() == TransactionStatus.COMPLETED) {
                completedCount++;
                completedVolume = completedVolume.add(tx.getAmount());
                TypeAccumulator acc = byType.get(tx.getTransactionType());
                acc.count++;
                acc.amount = acc.amount.add(tx.getAmount());
            } else if (tx.getStatus() == TransactionStatus.FAILED) {
                failedCount++;
            }
        }

        BigDecimal deposits = MoneyUtil.scale(byType.get(TransactionType.DEPOSIT).amount);
        BigDecimal withdrawals = MoneyUtil.scale(byType.get(TransactionType.WITHDRAWAL).amount);
        BigDecimal transfers = MoneyUtil.scale(byType.get(TransactionType.INTERNAL_TRANSFER).amount);
        BigDecimal reversals = MoneyUtil.scale(byType.get(TransactionType.REVERSAL).amount);
        BigDecimal netCashFlow = MoneyUtil.scale(deposits.subtract(withdrawals));
        BigDecimal totalCustomerDeposits = MoneyUtil.scale(accountRepository.sumBalanceByAccountType(AccountType.SAVINGS));

        List<TypeBreakdownItem> breakdown = byType.entrySet().stream()
                .map(e -> new TypeBreakdownItem(
                        e.getKey(),
                        e.getValue().count,
                        MoneyUtil.format(MoneyUtil.scale(e.getValue().amount))
                ))
                .toList();

        return new FinancialSummaryResponse(
                effectiveFrom.toString(),
                effectiveTo.toString(),
                completedCount,
                failedCount,
                MoneyUtil.format(MoneyUtil.scale(completedVolume)),
                MoneyUtil.format(deposits),
                MoneyUtil.format(withdrawals),
                MoneyUtil.format(transfers),
                MoneyUtil.format(reversals),
                MoneyUtil.format(netCashFlow),
                MoneyUtil.format(totalCustomerDeposits),
                breakdown
        );
    }

    @Transactional(readOnly = true)
    public byte[] exportFinancialSummaryCsv(LocalDate fromDate, LocalDate toDate) {
        FinancialSummaryResponse summary = getFinancialSummary(fromDate, toDate);
        StringBuilder sb = new StringBuilder();
        sb.append("Section,Metric,Count,Amount_INR\n");
        appendCsvRow(sb, "Summary", "Period (" + summary.fromDate() + " to " + summary.toDate() + ")", "", "");
        appendCsvRow(sb, "Summary", "Completed Transactions", String.valueOf(summary.totalCompletedTransactions()), summary.totalCompletedVolume());
        appendCsvRow(sb, "Summary", "Failed Transactions", String.valueOf(summary.totalFailedTransactions()), "0.00");
        appendCsvRow(sb, "Summary", "Net Cash Desk Flow (Deposits - Withdrawals)", "", summary.netCashFlow());
        appendCsvRow(sb, "Summary", "Current Customer Savings Liability", "", summary.totalCustomerDepositsBalance());
        for (TypeBreakdownItem item : summary.breakdownByType()) {
            appendCsvRow(sb, "ByType", item.transactionType().name(), String.valueOf(item.completedCount()), item.completedAmount());
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    @Transactional(readOnly = true)
    public CustomerLimitsResponse getCustomerLimits(String userPublicId) {
        User customer = userRepository.findByPublicIdAndDeletedFalse(userPublicId.trim())
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Customer user not found."
                ));
        TransactionLimit override = transactionLimitRepository.findByUserId(customer.getId()).orElse(null);
        EffectiveLimits effective = transferLimitService.resolveEffectiveLimits(customer.getId());
        return new CustomerLimitsResponse(
                customer.getPublicId(),
                customer.getEmail(),
                MoneyUtil.format(effective.perTransferLimit()),
                MoneyUtil.format(effective.dailyLimit()),
                MoneyUtil.format(effective.monthlyLimit()),
                override != null,
                override != null && override.getUpdatedAt() != null ? override.getUpdatedAt().toString() : null
        );
    }

    @Transactional
    public CustomerLimitsResponse updateCustomerLimits(
            Long adminUserId,
            String userPublicId,
            UpdateCustomerLimitsRequest request,
            String ipAddress) {
        User admin = userRepository.findById(adminUserId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Admin not found."));
        User customer = userRepository.findByPublicIdAndDeletedFalse(userPublicId.trim())
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Customer user not found."));

        BigDecimal perTransfer = MoneyUtil.parsePositiveAmount(request.perTransferLimit());
        BigDecimal daily = MoneyUtil.parsePositiveAmount(request.dailyLimit());
        BigDecimal monthly = MoneyUtil.parsePositiveAmount(request.monthlyLimit());

        if (perTransfer.compareTo(daily) > 0 || daily.compareTo(monthly) > 0) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.VALIDATION_ERROR,
                    "Limits must satisfy: perTransferLimit <= dailyLimit <= monthlyLimit."
            );
        }

        TransactionLimit limit = transactionLimitRepository.findByUserId(customer.getId())
                .orElseGet(() -> new TransactionLimit(customer, perTransfer, daily, monthly, admin));
        limit.setPerTransferLimit(perTransfer);
        limit.setDailyLimit(daily);
        limit.setMonthlyLimit(monthly);
        limit.setUpdatedBy(admin);
        limit = transactionLimitRepository.save(limit);

        String reason = request.reason() != null && !request.reason().isBlank()
                ? request.reason().trim()
                : "Administrator configured per-customer transfer limits";
        auditService.record(
                adminUserId,
                "ADMIN_CUSTOMER_LIMITS_UPDATED",
                "TRANSACTION_LIMIT",
                customer.getPublicId(),
                ipAddress,
                AuditOutcome.SUCCESS,
                reason,
                "perTransfer=" + MoneyUtil.format(perTransfer)
                        + ",daily=" + MoneyUtil.format(daily)
                        + ",monthly=" + MoneyUtil.format(monthly)
        );

        return new CustomerLimitsResponse(
                customer.getPublicId(),
                customer.getEmail(),
                MoneyUtil.format(limit.getPerTransferLimit()),
                MoneyUtil.format(limit.getDailyLimit()),
                MoneyUtil.format(limit.getMonthlyLimit()),
                true,
                limit.getUpdatedAt() != null ? limit.getUpdatedAt().toString() : Instant.now().toString()
        );
    }

    @Transactional
    public CustomerLimitsResponse resetCustomerLimits(Long adminUserId, String userPublicId, String ipAddress) {
        User customer = userRepository.findByPublicIdAndDeletedFalse(userPublicId.trim())
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Customer user not found."));

        transactionLimitRepository.findByUserId(customer.getId()).ifPresent(existing -> {
            transactionLimitRepository.delete(existing);
            auditService.record(
                    adminUserId,
                    "ADMIN_CUSTOMER_LIMITS_RESET",
                    "TRANSACTION_LIMIT",
                    customer.getPublicId(),
                    ipAddress,
                    AuditOutcome.SUCCESS,
                    "Administrator reset customer limits to bank defaults",
                    null
            );
        });

        EffectiveLimits effective = transferLimitService.resolveEffectiveLimits(customer.getId());
        return new CustomerLimitsResponse(
                customer.getPublicId(),
                customer.getEmail(),
                MoneyUtil.format(effective.perTransferLimit()),
                MoneyUtil.format(effective.dailyLimit()),
                MoneyUtil.format(effective.monthlyLimit()),
                false,
                null
        );
    }

    private void validateSettingValue(String key, String value) {
        if (Set.of("DEMO_CASH_DESK_ENABLED", "BLOCK_CREDITS_ON_FROZEN_ACCOUNT", "FRAUD_HOLD_ENABLED").contains(key)) {
            if (!"true".equalsIgnoreCase(value) && !"false".equalsIgnoreCase(value)) {
                throw new BankException(
                        HttpStatus.BAD_REQUEST,
                        ErrorCode.VALIDATION_ERROR,
                        key + " must be 'true' or 'false'."
                );
            }
            return;
        }
        if (Set.of(
                "DEFAULT_MINIMUM_BALANCE",
                "DEFAULT_PER_TRANSFER_LIMIT",
                "DEFAULT_DAILY_LIMIT",
                "DEFAULT_MONTHLY_LIMIT",
                "BENEFICIARY_COOLING_MINUTES",
                "PIN_MAX_FAILED_ATTEMPTS"
        ).contains(key)) {
            try {
                BigDecimal numeric = new BigDecimal(value);
                if (numeric.compareTo(BigDecimal.ZERO) < 0) {
                    throw new IllegalArgumentException("Negative value");
                }
            } catch (Exception ex) {
                throw new BankException(
                        HttpStatus.BAD_REQUEST,
                        ErrorCode.VALIDATION_ERROR,
                        key + " must be a non-negative number."
                );
            }
        }
    }

    private AdminTransactionItem toAdminTransactionItem(Transaction tx) {
        return new AdminTransactionItem(
                tx.getPublicId(),
                tx.getReference(),
                tx.getTransactionType(),
                tx.getStatus(),
                MoneyUtil.format(tx.getAmount()),
                MaskingUtil.maskAccountNumber(tx.getFromAccount().getAccountNumber()),
                MaskingUtil.maskAccountNumber(tx.getToAccount().getAccountNumber()),
                tx.getFromAccount().getUser() != null
                        ? MaskingUtil.maskEmail(tx.getFromAccount().getUser().getEmail())
                        : "SYSTEM",
                tx.getToAccount().getUser() != null
                        ? MaskingUtil.maskEmail(tx.getToAccount().getUser().getEmail())
                        : "SYSTEM",
                tx.getDescription(),
                tx.getCategory(),
                tx.getFailureCode(),
                tx.getCreatedAt().toString(),
                tx.getCompletedAt() != null ? tx.getCompletedAt().toString() : null
        );
    }

    private AdminUserItem toAdminUserItem(User user) {
        List<RoleName> roles = user.getRoles().stream()
                .map(Role::getName)
                .sorted(Comparator.comparing(Enum::name))
                .toList();
        return new AdminUserItem(
                user.getPublicId(),
                user.getEmail(),
                user.getStatus(),
                roles,
                user.getLastLoginAt() != null ? user.getLastLoginAt().toString() : null,
                user.getCreatedAt().toString()
        );
    }

    private FraudAlertItem toFraudAlertItem(FraudAlert alert) {
        return new FraudAlertItem(
                alert.getPublicId(),
                alert.getAccount().getPublicId(),
                MaskingUtil.maskAccountNumber(alert.getAccount().getAccountNumber()),
                alert.getAccount().getUser() != null
                        ? MaskingUtil.maskEmail(alert.getAccount().getUser().getEmail())
                        : "SYSTEM",
                alert.getTransaction() != null ? alert.getTransaction().getReference() : null,
                alert.getTransaction() != null ? MoneyUtil.format(alert.getTransaction().getAmount()) : null,
                alert.getRuleTriggered(),
                alert.getRiskScore(),
                alert.getStatus(),
                alert.getReviewedBy() != null ? MaskingUtil.maskEmail(alert.getReviewedBy().getEmail()) : null,
                alert.getReviewNote(),
                alert.getReviewedAt() != null ? alert.getReviewedAt().toString() : null,
                alert.getCreatedAt().toString()
        );
    }

    private SystemSettingItem toSystemSettingItem(SystemSetting s) {
        return new SystemSettingItem(
                s.getSettingKey(),
                s.getSettingValue(),
                s.getDescription(),
                s.getUpdatedBy() != null ? s.getUpdatedBy().getEmail() : "SYSTEM",
                s.getUpdatedAt() != null ? s.getUpdatedAt().toString() : s.getCreatedAt().toString()
        );
    }

    private int clampSize(int size) {
        return Math.min(Math.max(size, 1), DEFAULT_MAX_PAGE_SIZE);
    }

    private void appendCsvRow(StringBuilder sb, String c1, String c2, String c3, String c4) {
        sb.append(escapeCsv(c1)).append(',')
                .append(escapeCsv(c2)).append(',')
                .append(escapeCsv(c3)).append(',')
                .append(escapeCsv(c4)).append('\n');
    }

    private String escapeCsv(String raw) {
        String value = raw == null ? "" : raw;
        if (!value.isEmpty() && (value.charAt(0) == '=' || value.charAt(0) == '+' || value.charAt(0) == '-' || value.charAt(0) == '@')) {
            value = "'" + value;
        }
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    private static final class DailyAccumulator {
        BigDecimal deposits = BigDecimal.ZERO;
        BigDecimal withdrawals = BigDecimal.ZERO;
        BigDecimal transfers = BigDecimal.ZERO;
        long count = 0;
    }

    private static final class TypeAccumulator {
        long count = 0;
        BigDecimal amount = BigDecimal.ZERO;
    }
}
