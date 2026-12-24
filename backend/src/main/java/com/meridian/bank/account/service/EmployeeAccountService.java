package com.meridian.bank.account.service;

import com.meridian.bank.account.dto.AccountResponse;
import com.meridian.bank.account.dto.AccountStatusActionRequest;
import com.meridian.bank.account.dto.EmployeeCustomerSummaryResponse;
import com.meridian.bank.account.dto.UnfreezeDecisionRequest;
import com.meridian.bank.account.dto.UnfreezeRequestResponse;
import com.meridian.bank.account.entity.Account;
import com.meridian.bank.account.entity.AccountStatus;
import com.meridian.bank.account.entity.AccountStatusHistory;
import com.meridian.bank.account.entity.AccountType;
import com.meridian.bank.account.entity.AccountUnfreezeRequest;
import com.meridian.bank.account.entity.UnfreezeRequestStatus;
import com.meridian.bank.account.mapper.AccountMapper;
import com.meridian.bank.account.repository.AccountRepository;
import com.meridian.bank.account.repository.AccountStatusHistoryRepository;
import com.meridian.bank.account.repository.AccountUnfreezeRequestRepository;
import com.meridian.bank.admin.entity.AuditOutcome;
import com.meridian.bank.admin.service.AuditService;
import com.meridian.bank.auth.entity.CustomerProfile;
import com.meridian.bank.auth.entity.User;
import com.meridian.bank.auth.repository.CustomerProfileRepository;
import com.meridian.bank.auth.repository.UserRepository;
import com.meridian.bank.common.exception.BankException;
import com.meridian.bank.common.exception.ErrorCode;
import com.meridian.bank.common.util.MaskingUtil;
import com.meridian.bank.notification.entity.Notification;
import com.meridian.bank.notification.repository.NotificationRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class EmployeeAccountService {

    private final CustomerProfileRepository profileRepository;
    private final UserRepository userRepository;
    private final AccountRepository accountRepository;
    private final AccountStatusHistoryRepository historyRepository;
    private final AccountUnfreezeRequestRepository unfreezeRequestRepository;
    private final NotificationRepository notificationRepository;
    private final AccountMapper accountMapper;
    private final AuditService auditService;

    public EmployeeAccountService(
            CustomerProfileRepository profileRepository,
            UserRepository userRepository,
            AccountRepository accountRepository,
            AccountStatusHistoryRepository historyRepository,
            AccountUnfreezeRequestRepository unfreezeRequestRepository,
            NotificationRepository notificationRepository,
            AccountMapper accountMapper,
            AuditService auditService) {
        this.profileRepository = profileRepository;
        this.userRepository = userRepository;
        this.accountRepository = accountRepository;
        this.historyRepository = historyRepository;
        this.unfreezeRequestRepository = unfreezeRequestRepository;
        this.notificationRepository = notificationRepository;
        this.accountMapper = accountMapper;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public Page<EmployeeCustomerSummaryResponse> searchCustomers(String query, int page, int size) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 50));
        Page<CustomerProfile> profiles = profileRepository.searchCustomers(query != null ? query.trim() : "", pageable);
        List<Long> userIds = profiles.getContent().stream().map(p -> p.getUser().getId()).toList();
        Map<Long, Long> accountCountByUser = userIds.isEmpty()
                ? Map.of()
                : userIds.stream().collect(Collectors.toMap(
                        id -> id,
                        id -> (long) accountRepository.findByUserIdOrderByCreatedAtAsc(id).size()
                ));

        return profiles.map(p -> new EmployeeCustomerSummaryResponse(
                p.getUser().getPublicId(),
                p.getFirstName(),
                p.getLastName(),
                MaskingUtil.maskEmail(p.getUser().getEmail()),
                MaskingUtil.maskPhone(p.getPhone()),
                p.getKycStatus(),
                p.getUser().getStatus(),
                accountCountByUser.getOrDefault(p.getUser().getId(), 0L).intValue(),
                p.getCreatedAt().toString()
        ));
    }

    @Transactional(readOnly = true)
    public EmployeeCustomerSummaryResponse.CustomerDetailResponse getCustomerDetail(String userPublicId) {
        User user = userRepository.findByPublicIdAndDeletedFalse(userPublicId)
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Customer not found."
                ));
        CustomerProfile profile = profileRepository.findByUserId(user.getId())
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Customer profile not found."
                ));

        List<AccountResponse> accounts = accountRepository.findByUserIdOrderByCreatedAtAsc(user.getId())
                .stream()
                .map(a -> accountMapper.toAccountResponse(a, historyRepository.findByAccountIdOrderByCreatedAtDesc(a.getId())))
                .toList();

        return new EmployeeCustomerSummaryResponse.CustomerDetailResponse(
                user.getPublicId(),
                profile.getFirstName(),
                profile.getLastName(),
                MaskingUtil.maskEmail(user.getEmail()),
                MaskingUtil.maskPhone(profile.getPhone()),
                profile.getCity(),
                profile.getState(),
                profile.getKycStatus(),
                user.getStatus(),
                user.getLastLoginAt() != null ? user.getLastLoginAt().toString() : null,
                accounts
        );
    }

    @Transactional
    public AccountResponse freezeAccount(
            Long staffUserId,
            String accountPublicId,
            AccountStatusActionRequest request,
            String clientIp) {
        User staff = userRepository.findById(staffUserId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Staff user not found."));
        Account account = accountRepository.findByPublicId(accountPublicId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Account not found."));

        if (account.getAccountType() != AccountType.SAVINGS) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.ILLEGAL_ACCOUNT_STATE,
                    "System clearing accounts cannot be frozen."
            );
        }
        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.ILLEGAL_ACCOUNT_STATE,
                    "Only ACTIVE accounts can be frozen."
            );
        }

        String reason = request.reason().trim();
        account.setStatus(AccountStatus.FROZEN);
        account = accountRepository.save(account);
        historyRepository.save(new AccountStatusHistory(account, AccountStatus.ACTIVE, AccountStatus.FROZEN, staff, reason));

        if (account.getUser() != null) {
            notificationRepository.save(new Notification(
                    account.getUser(),
                    "ACCOUNT_FROZEN",
                    "Account frozen",
                    "Your account " + MaskingUtil.maskAccountNumber(account.getAccountNumber()) + " was frozen: " + reason
            ));
        }

        auditService.record(
                staffUserId,
                "ACCOUNT_FROZEN",
                "ACCOUNT",
                account.getPublicId(),
                clientIp,
                AuditOutcome.SUCCESS,
                reason,
                null
        );

        return accountMapper.toAccountResponse(account, historyRepository.findByAccountIdOrderByCreatedAtDesc(account.getId()));
    }

    @Transactional
    public UnfreezeRequestResponse requestUnfreeze(
            Long staffUserId,
            String accountPublicId,
            AccountStatusActionRequest request,
            String clientIp) {
        User staff = userRepository.findById(staffUserId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Staff user not found."));
        Account account = accountRepository.findByPublicId(accountPublicId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Account not found."));

        if (account.getStatus() != AccountStatus.FROZEN) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.ILLEGAL_ACCOUNT_STATE,
                    "Only FROZEN accounts can have an unfreeze request."
            );
        }
        if (unfreezeRequestRepository.existsByAccountIdAndStatus(account.getId(), UnfreezeRequestStatus.PENDING)) {
            throw new BankException(
                    HttpStatus.CONFLICT,
                    ErrorCode.CONFLICT,
                    "A pending unfreeze request already exists for this account."
            );
        }

        AccountUnfreezeRequest saved = unfreezeRequestRepository.save(
                new AccountUnfreezeRequest(account, staff, request.reason().trim())
        );

        auditService.record(
                staffUserId,
                "UNFREEZE_REQUEST_CREATED",
                "ACCOUNT_UNFREEZE_REQUEST",
                saved.getPublicId(),
                clientIp,
                AuditOutcome.SUCCESS,
                request.reason().trim(),
                null
        );

        return toUnfreezeResponse(saved);
    }

    @Transactional(readOnly = true)
    public Page<UnfreezeRequestResponse> listUnfreezeRequests(UnfreezeRequestStatus status, int page, int size) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 50));
        Page<AccountUnfreezeRequest> items = status != null
                ? unfreezeRequestRepository.findByStatusOrderByCreatedAtAsc(status, pageable)
                : unfreezeRequestRepository.findAllByOrderByCreatedAtDesc(pageable);
        return items.map(this::toUnfreezeResponse);
    }

    @Transactional
    public UnfreezeRequestResponse decideUnfreeze(
            Long adminUserId,
            String requestPublicId,
            UnfreezeDecisionRequest request,
            String clientIp) {
        if (request.decision() != UnfreezeRequestStatus.APPROVED && request.decision() != UnfreezeRequestStatus.REJECTED) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.VALIDATION_ERROR,
                    "Decision must be APPROVED or REJECTED."
            );
        }

        User admin = userRepository.findById(adminUserId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Admin user not found."));
        AccountUnfreezeRequest unfreezeReq = unfreezeRequestRepository.findByPublicId(requestPublicId)
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Unfreeze request not found."
                ));

        if (unfreezeReq.getStatus() != UnfreezeRequestStatus.PENDING) {
            throw new BankException(
                    HttpStatus.CONFLICT,
                    ErrorCode.CONFLICT,
                    "Unfreeze request has already been decided."
            );
        }

        // Enforce maker-checker separation of duties.
        if (unfreezeReq.getRequestedBy().getId().equals(adminUserId)) {
            auditService.record(
                    adminUserId,
                    "UNFREEZE_DECISION_BLOCKED",
                    "ACCOUNT_UNFREEZE_REQUEST",
                    unfreezeReq.getPublicId(),
                    clientIp,
                    AuditOutcome.FAILURE,
                    "Maker-checker violation: requester attempted to decide own unfreeze request",
                    null
            );
            throw new BankException(
                    HttpStatus.FORBIDDEN,
                    ErrorCode.SEPARATION_OF_DUTIES_VIOLATION,
                    "An unfreeze request must be reviewed by a different administrator than the requester."
            );
        }

        String note = request.reason().trim();
        unfreezeReq.decide(request.decision(), admin, note);
        Account account = unfreezeReq.getAccount();
        if (request.decision() == UnfreezeRequestStatus.APPROVED && account.getStatus() == AccountStatus.FROZEN) {
            account.setStatus(AccountStatus.ACTIVE);
            accountRepository.save(account);
            historyRepository.save(new AccountStatusHistory(account, AccountStatus.FROZEN, AccountStatus.ACTIVE, admin, note));
            if (account.getUser() != null) {
                notificationRepository.save(new Notification(
                        account.getUser(),
                        "ACCOUNT_UNFROZEN",
                        "Account unfrozen",
                        "Your account " + MaskingUtil.maskAccountNumber(account.getAccountNumber()) + " is active again: " + note
                ));
            }
        }

        unfreezeRequestRepository.save(unfreezeReq);
        auditService.record(
                adminUserId,
                "UNFREEZE_REQUEST_" + request.decision().name(),
                "ACCOUNT_UNFREEZE_REQUEST",
                unfreezeReq.getPublicId(),
                clientIp,
                AuditOutcome.SUCCESS,
                note,
                null
        );

        return toUnfreezeResponse(unfreezeReq);
    }

    private UnfreezeRequestResponse toUnfreezeResponse(AccountUnfreezeRequest req) {
        Account acct = req.getAccount();
        return new UnfreezeRequestResponse(
                req.getPublicId(),
                acct.getPublicId(),
                MaskingUtil.maskAccountNumber(acct.getAccountNumber()),
                acct.getUser() != null ? MaskingUtil.maskEmail(acct.getUser().getEmail()) : "***",
                MaskingUtil.maskEmail(req.getRequestedBy().getEmail()),
                req.getReason(),
                req.getStatus(),
                req.getDecidedBy() != null ? MaskingUtil.maskEmail(req.getDecidedBy().getEmail()) : null,
                req.getDecisionNote(),
                req.getDecidedAt() != null ? req.getDecidedAt().toString() : null,
                req.getCreatedAt().toString()
        );
    }
}
