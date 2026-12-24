package com.meridian.bank.beneficiary.service;

import com.meridian.bank.account.entity.Account;
import com.meridian.bank.account.entity.AccountStatus;
import com.meridian.bank.account.entity.AccountType;
import com.meridian.bank.account.repository.AccountRepository;
import com.meridian.bank.admin.entity.AuditOutcome;
import com.meridian.bank.admin.repository.SystemSettingRepository;
import com.meridian.bank.admin.service.AuditService;
import com.meridian.bank.auth.entity.CustomerProfile;
import com.meridian.bank.auth.entity.User;
import com.meridian.bank.auth.repository.CustomerProfileRepository;
import com.meridian.bank.auth.repository.UserRepository;
import com.meridian.bank.beneficiary.dto.BeneficiaryResponse;
import com.meridian.bank.beneficiary.dto.CreateBeneficiaryRequest;
import com.meridian.bank.beneficiary.entity.Beneficiary;
import com.meridian.bank.beneficiary.entity.BeneficiaryStatus;
import com.meridian.bank.beneficiary.event.BeneficiaryAddedEvent;
import com.meridian.bank.beneficiary.repository.BeneficiaryRepository;
import com.meridian.bank.common.exception.BankException;
import com.meridian.bank.common.exception.ErrorCode;
import com.meridian.bank.common.util.MaskingUtil;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
public class BeneficiaryService {

    private final BeneficiaryRepository beneficiaryRepository;
    private final AccountRepository accountRepository;
    private final UserRepository userRepository;
    private final CustomerProfileRepository profileRepository;
    private final SystemSettingRepository settingRepository;
    private final AuditService auditService;
    private final ApplicationEventPublisher eventPublisher;

    public BeneficiaryService(
            BeneficiaryRepository beneficiaryRepository,
            AccountRepository accountRepository,
            UserRepository userRepository,
            CustomerProfileRepository profileRepository,
            SystemSettingRepository settingRepository,
            AuditService auditService,
            ApplicationEventPublisher eventPublisher) {
        this.beneficiaryRepository = beneficiaryRepository;
        this.accountRepository = accountRepository;
        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
        this.settingRepository = settingRepository;
        this.auditService = auditService;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public BeneficiaryResponse addBeneficiary(Long userId, CreateBeneficiaryRequest request, String clientIp) {
        User customer = userRepository.findById(userId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "User not found."));

        String accountNumber = request.accountNumber().trim();
        String ifsc = request.ifscCode().trim().toUpperCase();

        Account targetAccount = accountRepository.findByAccountNumber(accountNumber)
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "No NFP account matches that account number."
                ));

        if (targetAccount.getAccountType() != AccountType.SAVINGS
                || targetAccount.getStatus() == AccountStatus.CLOSED
                || targetAccount.getStatus() == AccountStatus.PENDING_KYC) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.ILLEGAL_ACCOUNT_STATE,
                    "Beneficiary account must be an active savings account."
            );
        }

        if (targetAccount.getUser() != null && targetAccount.getUser().getId().equals(userId)) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.VALIDATION_ERROR,
                    "You cannot add your own account as a beneficiary."
            );
        }

        if (!targetAccount.getIfscCode().equalsIgnoreCase(ifsc)) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.VALIDATION_ERROR,
                    "IFSC code does not match the recipient branch."
            );
        }

        long coolingMinutes = getCoolingMinutes();
        Instant activeAfter = Instant.now().plus(Duration.ofMinutes(coolingMinutes));
        String cleanName = request.beneficiaryName().trim();
        String cleanNickname = (request.nickname() != null && !request.nickname().isBlank())
                ? request.nickname().trim()
                : null;

        Optional<Beneficiary> existingOpt = beneficiaryRepository.findByUserIdAndAccountNumber(userId, accountNumber);
        Beneficiary beneficiary;
        if (existingOpt.isPresent()) {
            Beneficiary existing = existingOpt.get();
            if (!existing.isDeleted()) {
                throw new BankException(
                        HttpStatus.CONFLICT,
                        ErrorCode.CONFLICT,
                        "This account is already saved in your beneficiaries."
                );
            }
            existing.restore(cleanName, ifsc, cleanNickname, activeAfter);
            beneficiary = beneficiaryRepository.save(existing);
        } else {
            beneficiary = beneficiaryRepository.save(new Beneficiary(
                    customer,
                    cleanName,
                    accountNumber,
                    ifsc,
                    cleanNickname,
                    activeAfter
            ));
        }

        if (coolingMinutes <= 0) {
            beneficiary.setStatus(BeneficiaryStatus.ACTIVE);
            beneficiary = beneficiaryRepository.save(beneficiary);
        }

        String masked = MaskingUtil.maskAccountNumber(accountNumber);
        auditService.record(
                userId,
                "BENEFICIARY_ADDED",
                "BENEFICIARY",
                beneficiary.getPublicId(),
                clientIp,
                AuditOutcome.SUCCESS,
                "Added beneficiary " + masked,
                null
        );

        String firstName = profileRepository.findByUserId(userId)
                .map(CustomerProfile::getFirstName)
                .orElse("Customer");
        eventPublisher.publishEvent(new BeneficiaryAddedEvent(
                userId,
                customer.getEmail(),
                firstName,
                cleanName,
                masked,
                coolingMinutes
        ));

        return toResponse(beneficiary);
    }

    @Transactional
    public List<BeneficiaryResponse> listMyBeneficiaries(Long userId) {
        List<Beneficiary> list = beneficiaryRepository.findByUserIdAndDeletedFalseOrderByCreatedAtDesc(userId);
        Instant now = Instant.now();
        for (Beneficiary b : list) {
            if (b.getStatus() == BeneficiaryStatus.PENDING && !b.getActiveAfter().isAfter(now)) {
                b.setStatus(BeneficiaryStatus.ACTIVE);
                beneficiaryRepository.save(b);
            }
        }
        return list.stream().map(this::toResponse).toList();
    }

    @Transactional
    public void deleteBeneficiary(Long userId, String publicId, String clientIp) {
        Beneficiary beneficiary = beneficiaryRepository.findByPublicIdAndUserIdAndDeletedFalse(publicId, userId)
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Beneficiary not found."
                ));

        beneficiary.markDeleted();
        beneficiaryRepository.save(beneficiary);

        auditService.record(
                userId,
                "BENEFICIARY_DELETED",
                "BENEFICIARY",
                beneficiary.getPublicId(),
                clientIp,
                AuditOutcome.SUCCESS,
                "Soft-deleted beneficiary " + MaskingUtil.maskAccountNumber(beneficiary.getAccountNumber()),
                null
        );
    }

    // Evaluates cooling period cleanly for both reads and Module 7 transfer checks.
    @Transactional
    public Beneficiary requireActiveBeneficiaryForTransfer(Long userId, String publicId) {
        Beneficiary beneficiary = beneficiaryRepository.findByPublicIdAndUserIdAndDeletedFalse(publicId, userId)
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Beneficiary not found."
                ));
        return validateAndActivateBeneficiary(beneficiary);
    }

    @Transactional
    public Beneficiary requireActiveBeneficiaryByAccountNumberForTransfer(Long userId, String accountNumber) {
        Beneficiary beneficiary = beneficiaryRepository
                .findByUserIdAndAccountNumberAndDeletedFalse(userId, accountNumber)
                .orElseThrow(() -> new BankException(
                        HttpStatus.BAD_REQUEST,
                        ErrorCode.ILLEGAL_ACCOUNT_STATE,
                        "Recipient account must be added as an active beneficiary before transferring."
                ));
        return validateAndActivateBeneficiary(beneficiary);
    }

    private Beneficiary validateAndActivateBeneficiary(Beneficiary beneficiary) {
        if (beneficiary.getStatus() == BeneficiaryStatus.BLOCKED) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.ILLEGAL_ACCOUNT_STATE,
                    "This beneficiary is blocked and cannot receive transfers."
            );
        }
        if (beneficiary.getStatus() == BeneficiaryStatus.PENDING) {
            if (!beneficiary.getActiveAfter().isAfter(Instant.now())) {
                beneficiary.setStatus(BeneficiaryStatus.ACTIVE);
                beneficiary = beneficiaryRepository.save(beneficiary);
            } else {
                long remaining = Math.max(1, Duration.between(Instant.now(), beneficiary.getActiveAfter()).getSeconds());
                throw new BankException(
                        HttpStatus.BAD_REQUEST,
                        ErrorCode.ILLEGAL_ACCOUNT_STATE,
                        "Beneficiary is in cooling period (" + remaining + " seconds remaining)."
                );
            }
        }
        return beneficiary;
    }

    private long getCoolingMinutes() {
        return settingRepository.findBySettingKey("BENEFICIARY_COOLING_MINUTES")
                .map(s -> {
                    try {
                        return Long.parseLong(s.getSettingValue().trim());
                    } catch (NumberFormatException ex) {
                        return 30L;
                    }
                })
                .orElse(30L);
    }

    private BeneficiaryResponse toResponse(Beneficiary b) {
        long remainingSeconds = 0L;
        if (b.getStatus() == BeneficiaryStatus.PENDING) {
            long diff = Duration.between(Instant.now(), b.getActiveAfter()).getSeconds();
            remainingSeconds = Math.max(0L, diff);
        }
        return new BeneficiaryResponse(
                b.getPublicId(),
                b.getBeneficiaryName(),
                MaskingUtil.maskAccountNumber(b.getAccountNumber()),
                b.getIfscCode(),
                b.getNickname(),
                b.getStatus(),
                b.getActiveAfter().toString(),
                remainingSeconds,
                b.getCreatedAt().toString()
        );
    }
}
