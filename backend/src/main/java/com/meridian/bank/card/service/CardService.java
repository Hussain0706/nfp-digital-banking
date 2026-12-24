package com.meridian.bank.card.service;

import com.meridian.bank.account.entity.Account;
import com.meridian.bank.account.entity.AccountStatus;
import com.meridian.bank.account.entity.AccountType;
import com.meridian.bank.account.repository.AccountRepository;
import com.meridian.bank.admin.entity.AuditOutcome;
import com.meridian.bank.admin.service.AuditService;
import com.meridian.bank.auth.entity.User;
import com.meridian.bank.auth.repository.UserRepository;
import com.meridian.bank.card.dto.CardDtos.CardResponse;
import com.meridian.bank.card.dto.CardDtos.IssueCardRequest;
import com.meridian.bank.card.dto.CardDtos.UpdateCardControlsRequest;
import com.meridian.bank.card.entity.CardStatus;
import com.meridian.bank.card.entity.VirtualCard;
import com.meridian.bank.card.repository.VirtualCardRepository;
import com.meridian.bank.common.exception.BankException;
import com.meridian.bank.common.exception.ErrorCode;
import com.meridian.bank.common.util.MaskingUtil;
import com.meridian.bank.common.util.MoneyUtil;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

@Service
public class CardService {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final BigDecimal DEFAULT_DAILY_LIMIT = new BigDecimal("25000.00");
    private static final BigDecimal MIN_DAILY_LIMIT = new BigDecimal("1000.00");
    private static final BigDecimal MAX_DAILY_LIMIT = new BigDecimal("200000.00");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final VirtualCardRepository cardRepository;
    private final AccountRepository accountRepository;
    private final UserRepository userRepository;
    private final AuditService auditService;

    public CardService(
            VirtualCardRepository cardRepository,
            AccountRepository accountRepository,
            UserRepository userRepository,
            AuditService auditService) {
        this.cardRepository = cardRepository;
        this.accountRepository = accountRepository;
        this.userRepository = userRepository;
        this.auditService = auditService;
    }

    @Transactional
    public CardResponse issueCard(Long userId, IssueCardRequest request, String clientIp) {
        if (cardRepository.countByUserIdAndStatusNot(userId, CardStatus.BLOCKED) >= 3) {
            throw new BankException(
                    HttpStatus.CONFLICT,
                    ErrorCode.CONFLICT,
                    "You can hold at most 3 active or frozen virtual debit cards."
            );
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "User not found."));

        Account account = accountRepository.findByPublicIdAndUserId(request.accountPublicId().trim(), userId)
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Savings account not found."
                ));
        if (account.getAccountType() != AccountType.SAVINGS || account.getStatus() != AccountStatus.ACTIVE) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.ILLEGAL_ACCOUNT_STATE,
                    "Account must be an ACTIVE savings account to issue a virtual debit card."
            );
        }

        BigDecimal limit = (request.dailyLimit() != null && !request.dailyLimit().isBlank())
                ? validateCardLimit(MoneyUtil.parsePositiveAmount(request.dailyLimit()))
                : DEFAULT_DAILY_LIMIT;

        String lastFour = String.format("%04d", RANDOM.nextInt(10000));
        String masked = "4582 **** **** " + lastFour;
        LocalDate expiry = LocalDate.now(IST).plusYears(4);

        VirtualCard card = new VirtualCard(
                user,
                account,
                request.cardLabel().trim(),
                masked,
                lastFour,
                expiry.getMonthValue(),
                expiry.getYear(),
                limit
        );
        card = cardRepository.save(card);

        auditService.record(
                userId,
                "VIRTUAL_CARD_ISSUED",
                "VIRTUAL_CARD",
                card.getPublicId(),
                clientIp,
                AuditOutcome.SUCCESS,
                "Issued virtual debit card ending in " + lastFour,
                null
        );
        return toResponse(card);
    }

    @Transactional(readOnly = true)
    public List<CardResponse> listMine(Long userId) {
        return cardRepository.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional
    public CardResponse updateControls(
            Long userId,
            String cardPublicId,
            UpdateCardControlsRequest request,
            String clientIp) {
        VirtualCard card = cardRepository.findByPublicIdAndUserId(cardPublicId.trim(), userId)
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Virtual card not found."
                ));

        if (card.getStatus() == CardStatus.BLOCKED) {
            throw new BankException(
                    HttpStatus.CONFLICT,
                    ErrorCode.CONFLICT,
                    "Blocked virtual cards cannot be modified. Issue a new virtual card instead."
            );
        }

        BigDecimal nextLimit = (request.dailyLimit() != null && !request.dailyLimit().isBlank())
                ? validateCardLimit(MoneyUtil.parsePositiveAmount(request.dailyLimit()))
                : null;

        card.updateControls(
                request.status(),
                nextLimit,
                request.onlinePaymentsEnabled(),
                request.contactlessEnabled(),
                request.internationalEnabled()
        );
        card = cardRepository.save(card);

        auditService.record(
                userId,
                "VIRTUAL_CARD_CONTROLS_UPDATED",
                "VIRTUAL_CARD",
                card.getPublicId(),
                clientIp,
                AuditOutcome.SUCCESS,
                "Updated controls for card ending in " + card.getLastFour(),
                "status=" + card.getStatus()
                        + ",dailyLimit=" + MoneyUtil.format(card.getDailyLimit())
                        + ",online=" + card.isOnlinePaymentsEnabled()
                        + ",contactless=" + card.isContactlessEnabled()
                        + ",intl=" + card.isInternationalEnabled()
        );
        return toResponse(card);
    }

    private BigDecimal validateCardLimit(BigDecimal limit) {
        if (limit.compareTo(MIN_DAILY_LIMIT) < 0 || limit.compareTo(MAX_DAILY_LIMIT) > 0) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.INVALID_AMOUNT,
                    "Card daily limit must be between ₹1,000.00 and ₹2,00,000.00."
            );
        }
        return limit;
    }

    private CardResponse toResponse(VirtualCard card) {
        return new CardResponse(
                card.getPublicId(),
                card.getAccount().getPublicId(),
                MaskingUtil.maskAccountNumber(card.getAccount().getAccountNumber()),
                card.getCardLabel(),
                card.getCardNumberMasked(),
                card.getLastFour(),
                card.getExpiryMonth(),
                card.getExpiryYear(),
                card.getNetwork(),
                card.getStatus(),
                MoneyUtil.format(card.getDailyLimit()),
                card.isOnlinePaymentsEnabled(),
                card.isContactlessEnabled(),
                card.isInternationalEnabled(),
                card.getCreatedAt().toString()
        );
    }
}
