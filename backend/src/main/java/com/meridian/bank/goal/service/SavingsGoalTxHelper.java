package com.meridian.bank.goal.service;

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
import com.meridian.bank.goal.dto.SavingsGoalDtos.CreateGoalRequest;
import com.meridian.bank.goal.dto.SavingsGoalDtos.SavingsGoalResponse;
import com.meridian.bank.goal.entity.SavingsGoal;
import com.meridian.bank.goal.entity.SavingsGoalStatus;
import com.meridian.bank.goal.repository.SavingsGoalRepository;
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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
public class SavingsGoalTxHelper {

    private static final BigDecimal MIN_TARGET = new BigDecimal("500.00");

    private final SavingsGoalRepository goalRepository;
    private final AccountRepository accountRepository;
    private final UserRepository userRepository;
    private final CustomerProfileRepository profileRepository;
    private final IdempotencyService idempotencyService;
    private final LedgerPostingService ledgerPostingService;
    private final ApplicationEventPublisher eventPublisher;

    public SavingsGoalTxHelper(
            SavingsGoalRepository goalRepository,
            AccountRepository accountRepository,
            UserRepository userRepository,
            CustomerProfileRepository profileRepository,
            IdempotencyService idempotencyService,
            LedgerPostingService ledgerPostingService,
            ApplicationEventPublisher eventPublisher) {
        this.goalRepository = goalRepository;
        this.accountRepository = accountRepository;
        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
        this.idempotencyService = idempotencyService;
        this.ledgerPostingService = ledgerPostingService;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public SavingsGoalResponse createGoalTx(Long userId, CreateGoalRequest request) {
        BigDecimal target = MoneyUtil.parsePositiveAmount(request.targetAmount());
        if (target.compareTo(MIN_TARGET) < 0) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.INVALID_AMOUNT,
                    "Minimum savings goal target is ₹500.00."
            );
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "User not found."));
        Account account = accountRepository.findByPublicIdAndUserId(request.sourceAccountPublicId().trim(), userId)
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Source savings account not found."
                ));
        if (account.getAccountType() != AccountType.SAVINGS || account.getStatus() != AccountStatus.ACTIVE) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.ILLEGAL_ACCOUNT_STATE,
                    "Source account must be an ACTIVE savings account."
            );
        }

        SavingsGoal goal = new SavingsGoal(user, account, request.name().trim(), target, request.targetDate());
        goal = goalRepository.save(goal);
        return toResponse(goal);
    }

    @Transactional
    public SavingsGoalResponse contributeTx(
            Long userId,
            String goalPublicId,
            String idempotencyKey,
            String requestHash,
            BigDecimal amount) {
        Optional<SavingsGoalResponse> cached = idempotencyService.findCachedResponse(
                userId,
                idempotencyKey,
                requestHash,
                SavingsGoalResponse.class
        );
        if (cached.isPresent()) {
            return cached.get();
        }

        SavingsGoal owned = goalRepository.findByPublicIdAndUserId(goalPublicId.trim(), userId)
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Savings goal not found."
                ));
        SavingsGoal goal = goalRepository.findByIdForUpdate(owned.getId()).orElseThrow();
        if (goal.getStatus() == SavingsGoalStatus.CANCELLED) {
            throw new BankException(
                    HttpStatus.CONFLICT,
                    ErrorCode.CONFLICT,
                    "Cannot contribute to a cancelled savings goal."
            );
        }

        Long sourceAccountId = goal.getSourceAccount().getId();
        Long poolAccountId = accountRepository.findIdBySystemAccountCode(SystemAccountCode.SAVINGS_GOAL_POOL)
                .orElseThrow(() -> new BankException(
                        HttpStatus.INTERNAL_SERVER_ERROR,
                        ErrorCode.INTERNAL_ERROR,
                        "Savings goal system pool account is missing."
                ));

        List<Long> sortedIds = sourceAccountId < poolAccountId
                ? List.of(sourceAccountId, poolAccountId)
                : List.of(poolAccountId, sourceAccountId);
        Map<Long, Account> locked = accountRepository.findAllByIdInForUpdate(sortedIds).stream()
                .collect(Collectors.toMap(Account::getId, Function.identity()));
        Account sourceAccount = locked.get(sourceAccountId);
        Account goalPool = locked.get(poolAccountId);

        if (sourceAccount.getStatus() != AccountStatus.ACTIVE) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.ILLEGAL_ACCOUNT_STATE,
                    "Linked savings account must be ACTIVE."
            );
        }

        BigDecimal afterDebit = sourceAccount.getBalance().subtract(amount);
        if (sourceAccount.getBalance().compareTo(amount) < 0) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.INSUFFICIENT_FUNDS,
                    "Insufficient funds to fund savings goal."
            );
        }
        if (afterDebit.compareTo(sourceAccount.getMinimumBalance()) < 0) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.MINIMUM_BALANCE_BREACH,
                    "Contribution would bring balance below minimum balance of ₹"
                            + MoneyUtil.format(sourceAccount.getMinimumBalance()) + "."
            );
        }

        User user = goal.getUser();
        Transaction tx = ledgerPostingService.postBalancedMovement(
                sourceAccount,
                goalPool,
                user,
                TransactionType.INTERNAL_TRANSFER,
                amount,
                "Savings Goal contribution: " + goal.getName(),
                "Savings Goal"
        );

        goal.addContribution(amount);
        goal = goalRepository.save(goal);
        SavingsGoalResponse response = toResponse(goal);
        idempotencyService.storeResponse(user, idempotencyKey, requestHash, HttpStatus.OK.value(), response);

        String firstName = profileRepository.findByUserId(userId)
                .map(CustomerProfile::getFirstName)
                .orElse("Customer");
        eventPublisher.publishEvent(new TransactionCompletedEvent(
                userId,
                user.getEmail(),
                firstName,
                tx.getReference(),
                TransactionType.INTERNAL_TRANSFER,
                "DEBIT",
                MoneyUtil.format(amount),
                MoneyUtil.format(sourceAccount.getBalance()),
                "Added to savings goal: " + goal.getName()
        ));

        return response;
    }

    @Transactional
    public SavingsGoalResponse cancelAndReleaseTx(Long userId, String goalPublicId) {
        SavingsGoal owned = goalRepository.findByPublicIdAndUserId(goalPublicId.trim(), userId)
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Savings goal not found."
                ));
        SavingsGoal goal = goalRepository.findByIdForUpdate(owned.getId()).orElseThrow();
        if (goal.getStatus() == SavingsGoalStatus.CANCELLED) {
            throw new BankException(
                    HttpStatus.CONFLICT,
                    ErrorCode.CONFLICT,
                    "Savings goal is already released and cancelled."
            );
        }

        BigDecimal releaseAmount = MoneyUtil.scale(goal.getCurrentAmount());
        if (releaseAmount.compareTo(BigDecimal.ZERO) > 0) {
            Long sourceAccountId = goal.getSourceAccount().getId();
            Long poolAccountId = accountRepository.findIdBySystemAccountCode(SystemAccountCode.SAVINGS_GOAL_POOL)
                    .orElseThrow();
            List<Long> sortedIds = sourceAccountId < poolAccountId
                    ? List.of(sourceAccountId, poolAccountId)
                    : List.of(poolAccountId, sourceAccountId);
            Map<Long, Account> locked = accountRepository.findAllByIdInForUpdate(sortedIds).stream()
                    .collect(Collectors.toMap(Account::getId, Function.identity()));
            Account targetAccount = locked.get(sourceAccountId);
            Account goalPool = locked.get(poolAccountId);

            if (targetAccount.getStatus() != AccountStatus.ACTIVE) {
                throw new BankException(
                        HttpStatus.BAD_REQUEST,
                        ErrorCode.ILLEGAL_ACCOUNT_STATE,
                        "Linked savings account must be ACTIVE to release goal funds."
                );
            }

            User user = goal.getUser();
            Transaction tx = ledgerPostingService.postBalancedMovement(
                    goalPool,
                    targetAccount,
                    user,
                    TransactionType.DEPOSIT,
                    releaseAmount,
                    "Savings Goal funds released: " + goal.getName(),
                    "Savings Goal"
            );

            String firstName = profileRepository.findByUserId(userId)
                    .map(CustomerProfile::getFirstName)
                    .orElse("Customer");
            eventPublisher.publishEvent(new TransactionCompletedEvent(
                    userId,
                    user.getEmail(),
                    firstName,
                    tx.getReference(),
                    TransactionType.DEPOSIT,
                    "CREDIT",
                    MoneyUtil.format(releaseAmount),
                    MoneyUtil.format(targetAccount.getBalance()),
                    "Released savings goal: " + goal.getName()
            ));
        }

        goal.markReleasedAndCancelled();
        goal = goalRepository.save(goal);
        return toResponse(goal);
    }

    public SavingsGoalResponse toResponse(SavingsGoal g) {
        double pct = g.getTargetAmount().compareTo(BigDecimal.ZERO) > 0
                ? Math.min(100.0, g.getCurrentAmount()
                        .multiply(new BigDecimal("100"))
                        .divide(g.getTargetAmount(), 2, RoundingMode.HALF_EVEN)
                        .doubleValue())
                : 0.0;
        return new SavingsGoalResponse(
                g.getPublicId(),
                g.getSourceAccount().getPublicId(),
                MaskingUtil.maskAccountNumber(g.getSourceAccount().getAccountNumber()),
                g.getName(),
                MoneyUtil.format(g.getTargetAmount()),
                MoneyUtil.format(g.getCurrentAmount()),
                pct,
                g.getTargetDate() != null ? g.getTargetDate().toString() : null,
                g.getStatus(),
                g.getCompletedAt() != null ? g.getCompletedAt().toString() : null,
                g.getCreatedAt().toString()
        );
    }
}
