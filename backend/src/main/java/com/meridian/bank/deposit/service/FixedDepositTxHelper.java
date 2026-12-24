package com.meridian.bank.deposit.service;

import com.meridian.bank.account.entity.Account;
import com.meridian.bank.account.entity.AccountStatus;
import com.meridian.bank.account.entity.AccountType;
import com.meridian.bank.account.entity.SystemAccountCode;
import com.meridian.bank.account.repository.AccountRepository;
import com.meridian.bank.auth.entity.CustomerProfile;
import com.meridian.bank.auth.entity.User;
import com.meridian.bank.auth.repository.CustomerProfileRepository;
import com.meridian.bank.auth.repository.UserRepository;
import com.meridian.bank.common.exception.BankException;
import com.meridian.bank.common.exception.ErrorCode;
import com.meridian.bank.common.util.MaskingUtil;
import com.meridian.bank.common.util.MoneyUtil;
import com.meridian.bank.deposit.dto.FixedDepositDtos.FixedDepositResponse;
import com.meridian.bank.deposit.dto.FixedDepositDtos.OpenFixedDepositRequest;
import com.meridian.bank.deposit.entity.FixedDeposit;
import com.meridian.bank.deposit.entity.FixedDepositStatus;
import com.meridian.bank.deposit.repository.FixedDepositRepository;
import com.meridian.bank.notification.entity.Notification;
import com.meridian.bank.notification.repository.NotificationRepository;
import com.meridian.bank.transaction.entity.Transaction;
import com.meridian.bank.transaction.entity.TransactionType;
import com.meridian.bank.transaction.event.TransactionCompletedEvent;
import com.meridian.bank.transaction.service.LedgerPostingService;
import com.meridian.bank.transfer.service.IdempotencyService;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
public class FixedDepositTxHelper {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter FD_DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final String FD_ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static final BigDecimal MIN_PRINCIPAL = new BigDecimal("1000.00");
    private static final BigDecimal MAX_PRINCIPAL = new BigDecimal("5000000.00");
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal TWELVE = new BigDecimal("12");
    private static final BigDecimal DAYS_365 = new BigDecimal("365");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final FixedDepositRepository fixedDepositRepository;
    private final AccountRepository accountRepository;
    private final UserRepository userRepository;
    private final CustomerProfileRepository profileRepository;
    private final IdempotencyService idempotencyService;
    private final LedgerPostingService ledgerPostingService;
    private final NotificationRepository notificationRepository;
    private final ApplicationEventPublisher eventPublisher;

    public FixedDepositTxHelper(
            FixedDepositRepository fixedDepositRepository,
            AccountRepository accountRepository,
            UserRepository userRepository,
            CustomerProfileRepository profileRepository,
            IdempotencyService idempotencyService,
            LedgerPostingService ledgerPostingService,
            NotificationRepository notificationRepository,
            ApplicationEventPublisher eventPublisher) {
        this.fixedDepositRepository = fixedDepositRepository;
        this.accountRepository = accountRepository;
        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
        this.idempotencyService = idempotencyService;
        this.ledgerPostingService = ledgerPostingService;
        this.notificationRepository = notificationRepository;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public FixedDepositResponse openDepositTx(
            Long userId,
            String idempotencyKey,
            String requestHash,
            OpenFixedDepositRequest request) {
        Optional<FixedDepositResponse> cached = idempotencyService.findCachedResponse(
                userId,
                idempotencyKey,
                requestHash,
                FixedDepositResponse.class
        );
        if (cached.isPresent()) {
            return cached.get();
        }

        BigDecimal principal = MoneyUtil.parsePositiveAmount(request.principalAmount());
        if (principal.compareTo(MIN_PRINCIPAL) < 0 || principal.compareTo(MAX_PRINCIPAL) > 0) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.INVALID_AMOUNT,
                    "Fixed deposit principal must be between ₹1,000.00 and ₹50,00,000.00."
            );
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "User not found."));

        Long sourceAccountId = accountRepository.findIdByPublicIdAndUserId(request.sourceAccountPublicId().trim(), userId)
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Source savings account not found."
                ));
        Long poolAccountId = accountRepository.findIdBySystemAccountCode(SystemAccountCode.FD_PRINCIPAL_POOL)
                .orElseThrow(() -> new BankException(
                        HttpStatus.INTERNAL_SERVER_ERROR,
                        ErrorCode.INTERNAL_ERROR,
                        "Fixed deposit system pool account is missing."
                ));

        List<Long> sortedIds = sourceAccountId < poolAccountId
                ? List.of(sourceAccountId, poolAccountId)
                : List.of(poolAccountId, sourceAccountId);
        Map<Long, Account> locked = accountRepository.findAllByIdInForUpdate(sortedIds).stream()
                .collect(Collectors.toMap(Account::getId, Function.identity()));
        Account sourceAccount = locked.get(sourceAccountId);
        Account fdPool = locked.get(poolAccountId);

        if (sourceAccount.getAccountType() != AccountType.SAVINGS || sourceAccount.getStatus() != AccountStatus.ACTIVE) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.ILLEGAL_ACCOUNT_STATE,
                    "Source account must be an ACTIVE savings account."
            );
        }

        BigDecimal afterDebit = sourceAccount.getBalance().subtract(principal);
        if (sourceAccount.getBalance().compareTo(principal) < 0) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.INSUFFICIENT_FUNDS,
                    "Insufficient funds to book fixed deposit."
            );
        }
        if (afterDebit.compareTo(sourceAccount.getMinimumBalance()) < 0) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.MINIMUM_BALANCE_BREACH,
                    "Fixed deposit booking would breach minimum balance of ₹"
                            + MoneyUtil.format(sourceAccount.getMinimumBalance()) + "."
            );
        }

        BigDecimal annualRate = resolveRateForTenure(request.tenureMonths());
        BigDecimal totalInterest = principal
                .multiply(annualRate)
                .divide(HUNDRED, 8, RoundingMode.HALF_EVEN)
                .multiply(BigDecimal.valueOf(request.tenureMonths()))
                .divide(TWELVE, 2, RoundingMode.HALF_EVEN);
        BigDecimal maturityAmount = MoneyUtil.scale(principal.add(totalInterest));
        LocalDate todayIst = LocalDate.now(IST);
        LocalDate maturityDate = todayIst.plusMonths(request.tenureMonths());
        String depositNumber = generateDepositNumber(todayIst);

        Transaction bookingTx = ledgerPostingService.postBalancedMovement(
                sourceAccount,
                fdPool,
                user,
                TransactionType.INTERNAL_TRANSFER,
                principal,
                "Fixed Deposit booking " + depositNumber + " (" + request.tenureMonths() + "m @ " + annualRate + "%)",
                "Fixed Deposit"
        );

        FixedDeposit fd = new FixedDeposit(
                depositNumber,
                user,
                sourceAccount,
                principal,
                annualRate,
                request.tenureMonths(),
                maturityAmount,
                maturityDate,
                bookingTx.getReference()
        );
        fd = fixedDepositRepository.save(fd);

        FixedDepositResponse response = toResponse(fd);
        idempotencyService.storeResponse(user, idempotencyKey, requestHash, HttpStatus.CREATED.value(), response);

        String firstName = profileRepository.findByUserId(userId)
                .map(CustomerProfile::getFirstName)
                .orElse("Customer");
        eventPublisher.publishEvent(new TransactionCompletedEvent(
                userId,
                user.getEmail(),
                firstName,
                bookingTx.getReference(),
                TransactionType.INTERNAL_TRANSFER,
                "DEBIT",
                MoneyUtil.format(principal),
                MoneyUtil.format(sourceAccount.getBalance()),
                "Fixed Deposit " + depositNumber + " booked"
        ));

        return response;
    }

    @Transactional
    public FixedDepositResponse settleDepositTx(Long userId, String publicId) {
        FixedDeposit owned = fixedDepositRepository.findByPublicIdAndUserId(publicId.trim(), userId)
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Fixed deposit not found."
                ));
        FixedDeposit fd = fixedDepositRepository.findByIdForUpdate(owned.getId()).orElseThrow();
        return settleLockedDeposit(fd, false);
    }

    @Transactional
    public boolean accrueAndSettleSingleTx(Long fdId, LocalDate todayIst) {
        FixedDeposit fd = fixedDepositRepository.findByIdForUpdate(fdId).orElse(null);
        if (fd == null || fd.getStatus() != FixedDepositStatus.ACTIVE) {
            return false;
        }

        if (fd.getLastAccruedDate() == null || fd.getLastAccruedDate().isBefore(todayIst)) {
            BigDecimal dailyInterest = fd.getPrincipalAmount()
                    .multiply(fd.getInterestRate())
                    .divide(HUNDRED, 8, RoundingMode.HALF_EVEN)
                    .divide(DAYS_365, 2, RoundingMode.HALF_EVEN);
            fd.addDailyAccrual(dailyInterest, todayIst);
            fixedDepositRepository.save(fd);
        }

        if (!todayIst.isBefore(fd.getMaturityDate())) {
            settleLockedDeposit(fd, true);
        }
        return true;
    }

    private FixedDepositResponse settleLockedDeposit(FixedDeposit fd, boolean isScheduledMaturity) {
        if (fd.getStatus() != FixedDepositStatus.ACTIVE) {
            throw new BankException(
                    HttpStatus.CONFLICT,
                    ErrorCode.CONFLICT,
                    "Fixed deposit is already settled (" + fd.getStatus() + ")."
            );
        }

        Long sourceAccountId = fd.getSourceAccount().getId();
        Long poolAccountId = accountRepository.findIdBySystemAccountCode(SystemAccountCode.FD_PRINCIPAL_POOL)
                .orElseThrow();
        Long interestAccountId = accountRepository.findIdBySystemAccountCode(SystemAccountCode.INTEREST_EXPENSE)
                .orElseThrow();

        List<Long> sortedIds = List.of(sourceAccountId, poolAccountId, interestAccountId).stream()
                .distinct()
                .sorted()
                .toList();
        Map<Long, Account> locked = accountRepository.findAllByIdInForUpdate(sortedIds).stream()
                .collect(Collectors.toMap(Account::getId, Function.identity()));

        Account targetAccount = locked.get(sourceAccountId);
        Account fdPool = locked.get(poolAccountId);
        Account interestExpense = locked.get(interestAccountId);

        if (targetAccount.getStatus() != AccountStatus.ACTIVE) {
            if (isScheduledMaturity) {
                // Keep ACTIVE until customer's savings account is unfrozen/reactivated.
                return toResponse(fd);
            }
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.ILLEGAL_ACCOUNT_STATE,
                    "Destination savings account must be ACTIVE to credit fixed deposit payout."
            );
        }

        LocalDate todayIst = LocalDate.now(IST);
        boolean matured = !todayIst.isBefore(fd.getMaturityDate());
        FixedDepositStatus finalStatus = matured ? FixedDepositStatus.MATURED : FixedDepositStatus.CLOSED_EARLY;

        BigDecimal interestPayout;
        if (matured) {
            interestPayout = MoneyUtil.scale(fd.getMaturityAmount().subtract(fd.getPrincipalAmount()));
        } else {
            // Premature withdrawal applies a 1.00% annualized penalty on accrued interest so far.
            BigDecimal accrued = MoneyUtil.scale(fd.getAccruedInterest());
            if (accrued.compareTo(BigDecimal.ZERO) > 0 && fd.getInterestRate().compareTo(BigDecimal.ONE) > 0) {
                BigDecimal reducedRate = fd.getInterestRate().subtract(BigDecimal.ONE);
                interestPayout = accrued
                        .multiply(reducedRate)
                        .divide(fd.getInterestRate(), 2, RoundingMode.HALF_EVEN);
            } else {
                interestPayout = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_EVEN);
            }
        }

        User owner = fd.getUser();
        Transaction principalTx = ledgerPostingService.postBalancedMovement(
                fdPool,
                targetAccount,
                owner,
                TransactionType.DEPOSIT,
                fd.getPrincipalAmount(),
                "Fixed Deposit " + (matured ? "maturity" : "early closure") + " principal " + fd.getDepositNumber(),
                "Fixed Deposit"
        );

        if (interestPayout.compareTo(BigDecimal.ZERO) > 0) {
            ledgerPostingService.postBalancedMovement(
                    interestExpense,
                    targetAccount,
                    owner,
                    TransactionType.DEPOSIT,
                    interestPayout,
                    "Fixed Deposit interest payout " + fd.getDepositNumber(),
                    "Interest Payout"
            );
        }

        fd.markSettled(finalStatus, interestPayout, principalTx.getReference());
        fixedDepositRepository.save(fd);

        String title = matured ? "Fixed Deposit matured" : "Fixed Deposit closed early";
        String body = String.format(
                "Fixed Deposit %s (%s) settled to your savings account: ₹%s principal + ₹%s interest.",
                fd.getDepositNumber(),
                finalStatus,
                MoneyUtil.format(fd.getPrincipalAmount()),
                MoneyUtil.format(interestPayout)
        );
        notificationRepository.save(new Notification(owner, "FIXED_DEPOSIT_SETTLED", title, body));

        String firstName = profileRepository.findByUserId(owner.getId())
                .map(CustomerProfile::getFirstName)
                .orElse("Customer");
        BigDecimal totalCredited = MoneyUtil.scale(fd.getPrincipalAmount().add(interestPayout));
        eventPublisher.publishEvent(new TransactionCompletedEvent(
                owner.getId(),
                owner.getEmail(),
                firstName,
                principalTx.getReference(),
                TransactionType.DEPOSIT,
                "CREDIT",
                MoneyUtil.format(totalCredited),
                MoneyUtil.format(targetAccount.getBalance()),
                title + " " + fd.getDepositNumber()
        ));

        return toResponse(fd);
    }

    public FixedDepositResponse toResponse(FixedDeposit fd) {
        return new FixedDepositResponse(
                fd.getPublicId(),
                fd.getDepositNumber(),
                fd.getSourceAccount().getPublicId(),
                MaskingUtil.maskAccountNumber(fd.getSourceAccount().getAccountNumber()),
                MoneyUtil.format(fd.getPrincipalAmount()),
                fd.getInterestRate().toPlainString(),
                fd.getTenureMonths(),
                MoneyUtil.format(fd.getAccruedInterest()),
                MoneyUtil.format(fd.getMaturityAmount()),
                fd.getMaturityDate().toString(),
                fd.getLastAccruedDate() != null ? fd.getLastAccruedDate().toString() : null,
                fd.getStatus(),
                fd.getBookingTxReference(),
                fd.getPayoutTxReference(),
                fd.getClosedAt() != null ? fd.getClosedAt().toString() : null,
                fd.getCreatedAt().toString()
        );
    }

    public static BigDecimal resolveRateForTenure(int tenureMonths) {
        if (tenureMonths < 6) {
            return new BigDecimal("6.25");
        }
        if (tenureMonths < 12) {
            return new BigDecimal("6.75");
        }
        if (tenureMonths < 24) {
            return new BigDecimal("7.25");
        }
        return new BigDecimal("7.50");
    }

    private String generateDepositNumber(LocalDate dateIst) {
        StringBuilder suffix = new StringBuilder(6);
        for (int i = 0; i < 6; i++) {
            suffix.append(FD_ALPHABET.charAt(RANDOM.nextInt(FD_ALPHABET.length())));
        }
        return "FD-" + FD_DATE_FMT.format(dateIst) + "-" + suffix;
    }
}
