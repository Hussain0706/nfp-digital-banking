package com.meridian.bank.account.service;

import com.meridian.bank.account.dto.KycDecisionRequest;
import com.meridian.bank.account.dto.KycDocumentResponse;
import com.meridian.bank.account.entity.KycDocument;
import com.meridian.bank.account.entity.KycDocumentType;
import com.meridian.bank.account.entity.KycReviewStatus;
import com.meridian.bank.account.event.KycDecisionEvent;
import com.meridian.bank.account.mapper.AccountMapper;
import com.meridian.bank.account.repository.KycDocumentRepository;
import com.meridian.bank.admin.entity.AuditOutcome;
import com.meridian.bank.admin.service.AuditService;
import com.meridian.bank.auth.entity.CustomerProfile;
import com.meridian.bank.auth.entity.KycStatus;
import com.meridian.bank.auth.entity.User;
import com.meridian.bank.auth.repository.CustomerProfileRepository;
import com.meridian.bank.auth.repository.UserRepository;
import com.meridian.bank.common.exception.BankException;
import com.meridian.bank.common.exception.ErrorCode;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@Service
public class KycService {

    private final KycDocumentRepository kycDocumentRepository;
    private final CustomerProfileRepository profileRepository;
    private final UserRepository userRepository;
    private final KycStorageService storageService;
    private final AccountService accountService;
    private final AccountMapper accountMapper;
    private final AuditService auditService;
    private final ApplicationEventPublisher eventPublisher;

    public KycService(
            KycDocumentRepository kycDocumentRepository,
            CustomerProfileRepository profileRepository,
            UserRepository userRepository,
            KycStorageService storageService,
            AccountService accountService,
            AccountMapper accountMapper,
            AuditService auditService,
            ApplicationEventPublisher eventPublisher) {
        this.kycDocumentRepository = kycDocumentRepository;
        this.profileRepository = profileRepository;
        this.userRepository = userRepository;
        this.storageService = storageService;
        this.accountService = accountService;
        this.accountMapper = accountMapper;
        this.auditService = auditService;
        this.eventPublisher = eventPublisher;
    }

    public record DocumentFilePayload(Resource resource, String contentType, String originalFilename) {
    }

    @Transactional
    public KycDocumentResponse submitDocument(
            Long userId,
            KycDocumentType documentType,
            String documentNumberMasked,
            MultipartFile file,
            String clientIp) {
        if (documentNumberMasked == null || !documentNumberMasked.trim().matches("^[A-Za-z0-9X\\-]{4,24}$")) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.VALIDATION_ERROR,
                    "Provide a masked placeholder reference (4 to 24 characters, e.g. DOC-XXXX-1234)."
            );
        }

        User customer = userRepository.findById(userId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "User not found."));
        CustomerProfile profile = profileRepository.findByUserId(userId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Profile not found."));

        KycStorageService.StoredFile stored = storageService.store(file);
        String safeOriginalName = file.getOriginalFilename() != null
                ? file.getOriginalFilename().replaceAll("[^A-Za-z0-9._-]", "_")
                : "kyc-document";

        KycDocument document = new KycDocument(
                customer,
                documentType,
                documentNumberMasked.trim().toUpperCase(),
                safeOriginalName,
                stored.storedFilename(),
                stored.normalizedContentType(),
                stored.sizeBytes()
        );
        document = kycDocumentRepository.save(document);

        profile.setKycStatus(KycStatus.PENDING);
        profileRepository.save(profile);

        auditService.record(
                userId,
                "KYC_SUBMITTED",
                "KYC_DOCUMENT",
                document.getPublicId(),
                clientIp,
                AuditOutcome.SUCCESS,
                "Customer submitted placeholder KYC document",
                null
        );

        return accountMapper.toKycDocumentResponse(document, profile);
    }

    @Transactional(readOnly = true)
    public List<KycDocumentResponse> getMyDocuments(Long userId) {
        CustomerProfile profile = profileRepository.findByUserId(userId).orElse(null);
        return kycDocumentRepository.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .map(doc -> accountMapper.toKycDocumentResponse(doc, profile))
                .toList();
    }

    @Transactional(readOnly = true)
    public Page<KycDocumentResponse> getPendingQueue(Pageable pageable) {
        return kycDocumentRepository.findByStatusOrderByCreatedAtAsc(KycReviewStatus.PENDING, pageable)
                .map(doc -> {
                    CustomerProfile profile = profileRepository.findByUserId(doc.getUser().getId()).orElse(null);
                    return accountMapper.toKycDocumentResponse(doc, profile);
                });
    }

    @Transactional(readOnly = true)
    public DocumentFilePayload loadDocumentFile(String documentPublicId) {
        KycDocument doc = kycDocumentRepository.findByPublicId(documentPublicId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "KYC document not found."));
        Resource resource = storageService.loadAsResource(doc.getStoredFilename());
        return new DocumentFilePayload(resource, doc.getContentType(), doc.getOriginalFilename());
    }

    @Transactional
    public KycDocumentResponse decide(
            String documentPublicId,
            Long reviewerUserId,
            KycDecisionRequest request,
            String clientIp) {
        if (request.decision() == KycReviewStatus.PENDING) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.VALIDATION_ERROR,
                    "Decision must be APPROVED or REJECTED."
            );
        }

        KycDocument doc = kycDocumentRepository.findByPublicId(documentPublicId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "KYC document not found."));

        if (doc.getStatus() != KycReviewStatus.PENDING) {
            throw new BankException(
                    HttpStatus.CONFLICT,
                    ErrorCode.CONFLICT,
                    "This KYC document has already been reviewed."
            );
        }

        // Separation of duties: nobody may review or approve their own KYC submission.
        if (doc.getUser().getId().equals(reviewerUserId)) {
            throw new BankException(
                    HttpStatus.FORBIDDEN,
                    ErrorCode.SEPARATION_OF_DUTIES_VIOLATION,
                    "You cannot approve or reject your own KYC request."
            );
        }

        User reviewer = userRepository.findById(reviewerUserId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Reviewer not found."));
        CustomerProfile profile = profileRepository.findByUserId(doc.getUser().getId())
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "Customer profile not found."));

        String cleanReason = request.reason().trim();
        if (request.decision() == KycReviewStatus.APPROVED) {
            doc.approve(reviewer);
            profile.setKycStatus(KycStatus.APPROVED);
            accountService.activateOrCreateSavingsAccountOnKycApproval(doc.getUser(), reviewer, cleanReason);
        } else {
            doc.reject(reviewer, cleanReason);
            profile.setKycStatus(KycStatus.REJECTED);
        }

        kycDocumentRepository.save(doc);
        profileRepository.save(profile);

        auditService.record(
                reviewerUserId,
                request.decision() == KycReviewStatus.APPROVED ? "KYC_APPROVED" : "KYC_REJECTED",
                "KYC_DOCUMENT",
                doc.getPublicId(),
                clientIp,
                AuditOutcome.SUCCESS,
                cleanReason,
                null
        );

        eventPublisher.publishEvent(new KycDecisionEvent(
                doc.getUser().getId(),
                doc.getUser().getEmail(),
                profile.getFirstName(),
                request.decision(),
                cleanReason
        ));

        return accountMapper.toKycDocumentResponse(doc, profile);
    }
}
