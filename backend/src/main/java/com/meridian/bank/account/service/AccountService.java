package com.meridian.bank.account.service;

import com.meridian.bank.account.dto.AccountBalanceResponse;
import com.meridian.bank.account.dto.AccountResponse;
import com.meridian.bank.account.dto.RevealAccountResponse;
import com.meridian.bank.account.entity.Account;
import com.meridian.bank.account.entity.AccountStatus;
import com.meridian.bank.account.entity.AccountStatusHistory;
import com.meridian.bank.account.entity.AccountType;
import com.meridian.bank.account.mapper.AccountMapper;
import com.meridian.bank.account.repository.AccountRepository;
import com.meridian.bank.account.repository.AccountStatusHistoryRepository;
import com.meridian.bank.admin.entity.AuditOutcome;
import com.meridian.bank.admin.repository.SystemSettingRepository;
import com.meridian.bank.admin.service.AuditService;
import com.meridian.bank.auth.entity.CustomerProfile;
import com.meridian.bank.auth.entity.KycStatus;
import com.meridian.bank.auth.entity.User;
import com.meridian.bank.auth.repository.CustomerProfileRepository;
import com.meridian.bank.auth.repository.UserRepository;
import com.meridian.bank.auth.service.SecurityPinService;
import com.meridian.bank.common.exception.BankException;
import com.meridian.bank.common.exception.ErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Service
public class AccountService {

    private final AccountRepository accountRepository;
    private final AccountStatusHistoryRepository historyRepository;
    private final CustomerProfileRepository profileRepository;
    private final UserRepository userRepository;
    private final SystemSettingRepository settingRepository;
    private final AccountNumberGenerator accountNumberGenerator;
    private final AccountMapper accountMapper;
    private final SecurityPinService securityPinService;
    private final AuditService auditService;
    private final String ifscPrefix;

    public AccountService(
            AccountRepository accountRepository,
            AccountStatusHistoryRepository historyRepository,
            CustomerProfileRepository profileRepository,
            UserRepository userRepository,
            SystemSettingRepository settingRepository,
            AccountNumberGenerator accountNumberGenerator,
            AccountMapper accountMapper,
            SecurityPinService securityPinService,
            AuditService auditService,
            @Value("${app.bank.ifsc-prefix:MTBK0000001}") String ifscPrefix) {
        this.accountRepository = accountRepository;
        this.historyRepository = historyRepository;
        this.profileRepository = profileRepository;
        this.userRepository = userRepository;
        this.settingRepository = settingRepository;
        this.accountNumberGenerator = accountNumberGenerator;
        this.accountMapper = accountMapper;
        this.securityPinService = securityPinService;
        this.auditService = auditService;
        this.ifscPrefix = ifscPrefix;
    }

    @Transactional
    public AccountResponse openSavingsAccount(Long userId, String clientIp) {
        User customer = userRepository.findById(userId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "User not found."));

        List<Account> existing = accountRepository.findByUserIdOrderByCreatedAtAsc(userId);
        boolean hasOpenAccount = existing.stream().anyMatch(a -> a.getStatus() != AccountStatus.CLOSED);
        if (hasOpenAccount) {
            throw new BankException(
                    HttpStatus.CONFLICT,
                    ErrorCode.CONFLICT,
                    "You already have an active or pending savings account."
            );
        }

        CustomerProfile profile = profileRepository.findByUserId(userId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Profile not found."));

        BigDecimal minBalance = settingRepository.findBySettingKey("DEFAULT_MINIMUM_BALANCE")
                .map(s -> new BigDecimal(s.getSettingValue()))
                .orElse(new BigDecimal("1000.00"));

        Account account = new Account(
                customer,
                accountNumberGenerator.generateUnique(),
                ifscPrefix,
                AccountType.SAVINGS,
                minBalance
        );

        boolean kycApproved = profile.getKycStatus() == KycStatus.APPROVED;
        if (kycApproved) {
            account.setStatus(AccountStatus.ACTIVE);
            account.setOpenedAt(Instant.now());
        } else {
            account.setStatus(AccountStatus.PENDING_KYC);
        }

        account = accountRepository.save(account);
        AccountStatusHistory history = historyRepository.save(new AccountStatusHistory(
                account,
                null,
                account.getStatus(),
                customer,
                kycApproved ? "Savings account opened (KYC already approved)" : "Savings account requested; awaiting KYC verification"
        ));

        auditService.record(
                userId,
                "ACCOUNT_OPEN_REQUESTED",
                "ACCOUNT",
                account.getPublicId(),
                clientIp,
                AuditOutcome.SUCCESS,
                "Savings account created with status " + account.getStatus(),
                null
        );

        return accountMapper.toAccountResponse(account, List.of(history));
    }

    // Called during employee KYC approval to activate pending savings accounts or create one if absent.
    @Transactional
    public void activateOrCreateSavingsAccountOnKycApproval(User customer, User reviewer, String reason) {
        List<Account> existing = accountRepository.findByUserIdOrderByCreatedAtAsc(customer.getId());
        List<Account> pendingAccounts = existing.stream()
                .filter(a -> a.getStatus() == AccountStatus.PENDING_KYC)
                .toList();

        if (!pendingAccounts.isEmpty()) {
            for (Account account : pendingAccounts) {
                transitionStatus(account, AccountStatus.ACTIVE, reviewer, reason);
            }
            return;
        }

        boolean hasActiveOrFrozen = existing.stream()
                .anyMatch(a -> a.getStatus() == AccountStatus.ACTIVE || a.getStatus() == AccountStatus.FROZEN);
        if (!hasActiveOrFrozen) {
            BigDecimal minBalance = settingRepository.findBySettingKey("DEFAULT_MINIMUM_BALANCE")
                    .map(s -> new BigDecimal(s.getSettingValue()))
                    .orElse(new BigDecimal("1000.00"));
            Account account = new Account(
                    customer,
                    accountNumberGenerator.generateUnique(),
                    ifscPrefix,
                    AccountType.SAVINGS,
                    minBalance
            );
            account.setStatus(AccountStatus.ACTIVE);
            account.setOpenedAt(Instant.now());
            account = accountRepository.save(account);
            historyRepository.save(new AccountStatusHistory(
                    account,
                    null,
                    AccountStatus.ACTIVE,
                    reviewer,
                    "Account opened automatically upon KYC approval: " + reason
            ));
        }
    }

    @Transactional
    public void transitionStatus(Account account, AccountStatus nextStatus, User actor, String reason) {
        AccountStatus current = account.getStatus();
        if (current == nextStatus) {
            return;
        }
        boolean allowed = switch (current) {
            case PENDING_KYC -> nextStatus == AccountStatus.ACTIVE || nextStatus == AccountStatus.CLOSED;
            case ACTIVE -> nextStatus == AccountStatus.FROZEN || nextStatus == AccountStatus.CLOSED;
            case FROZEN -> nextStatus == AccountStatus.ACTIVE || nextStatus == AccountStatus.CLOSED;
            case CLOSED -> false;
        };
        if (!allowed) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.ILLEGAL_ACCOUNT_STATE,
                    "Cannot move account from " + current + " to " + nextStatus + "."
            );
        }
        if (nextStatus == AccountStatus.CLOSED && account.getBalance().compareTo(BigDecimal.ZERO) != 0) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.ILLEGAL_ACCOUNT_STATE,
                    "Account balance must be zero before closing."
            );
        }

        account.setStatus(nextStatus);
        if (nextStatus == AccountStatus.ACTIVE && account.getOpenedAt() == null) {
            account.setOpenedAt(Instant.now());
        }
        if (nextStatus == AccountStatus.CLOSED) {
            account.setClosedAt(Instant.now());
        }
        accountRepository.save(account);

        historyRepository.save(new AccountStatusHistory(account, current, nextStatus, actor, reason));
    }

    @Transactional(readOnly = true)
    public List<AccountResponse> getMyAccounts(Long userId) {
        return accountRepository.findByUserIdOrderByCreatedAtAsc(userId).stream()
                .map(account -> accountMapper.toAccountResponse(
                        account,
                        historyRepository.findByAccountIdOrderByCreatedAtDesc(account.getId())
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public AccountResponse getMyAccountDetails(Long userId, String accountPublicId) {
        // Ownership enforced: returns 404 for another customer's account to hide existence.
        Account account = accountRepository.findByPublicIdAndUserId(accountPublicId, userId)
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Account not found."
                ));
        List<AccountStatusHistory> history = historyRepository.findByAccountIdOrderByCreatedAtDesc(account.getId());
        return accountMapper.toAccountResponse(account, history);
    }

    @Transactional(readOnly = true)
    public List<AccountBalanceResponse> getMyBalances(Long userId) {
        return accountRepository.findByUserIdOrderByCreatedAtAsc(userId).stream()
                .map(accountMapper::toBalanceResponse)
                .toList();
    }

    @Transactional
    public RevealAccountResponse revealAccountNumber(
            Long userId,
            String accountPublicId,
            String pin,
            String clientIp) {
        Account account = accountRepository.findByPublicIdAndUserId(accountPublicId, userId)
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Account not found."
                ));

        securityPinService.verifyPin(userId, pin, clientIp);

        auditService.record(
                userId,
                "ACCOUNT_NUMBER_REVEALED",
                "ACCOUNT",
                account.getPublicId(),
                clientIp,
                AuditOutcome.SUCCESS,
                "Customer unmasked full account number with PIN",
                null
        );

        return new RevealAccountResponse(account.getPublicId(), account.getAccountNumber());
    }
}
