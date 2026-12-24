package com.meridian.bank.transfer;

import com.meridian.bank.account.entity.Account;
import com.meridian.bank.account.entity.AccountStatus;
import com.meridian.bank.account.entity.AccountType;
import com.meridian.bank.account.repository.AccountRepository;
import com.meridian.bank.admin.repository.SystemSettingRepository;
import com.meridian.bank.admin.service.AuditService;
import com.meridian.bank.auth.entity.CustomerProfile;
import com.meridian.bank.auth.entity.User;
import com.meridian.bank.auth.entity.UserStatus;
import com.meridian.bank.auth.repository.CustomerProfileRepository;
import com.meridian.bank.auth.repository.UserRepository;
import com.meridian.bank.auth.service.SecurityPinService;
import com.meridian.bank.beneficiary.entity.Beneficiary;
import com.meridian.bank.beneficiary.entity.BeneficiaryStatus;
import com.meridian.bank.beneficiary.service.BeneficiaryService;
import com.meridian.bank.common.exception.BankException;
import com.meridian.bank.common.exception.ErrorCode;
import com.meridian.bank.fraud.service.FraudDetectionService;
import com.meridian.bank.transaction.entity.Transaction;
import com.meridian.bank.transaction.entity.TransactionStatus;
import com.meridian.bank.transaction.entity.TransactionType;
import com.meridian.bank.transaction.event.TransactionCompletedEvent;
import com.meridian.bank.transaction.repository.LedgerEntryRepository;
import com.meridian.bank.transaction.repository.TransactionRepository;
import com.meridian.bank.transaction.service.LedgerPostingService;
import com.meridian.bank.transfer.dto.CreateTransferRequest;
import com.meridian.bank.transfer.dto.TransferResponse;
import com.meridian.bank.transfer.service.IdempotencyService;
import com.meridian.bank.transfer.service.TransferLimitService;
import com.meridian.bank.transfer.service.TransferService;
import com.meridian.bank.transfer.service.TransferTxProcessor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TransferServiceUnitTest {

    @Mock
    private AccountRepository accountRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private CustomerProfileRepository profileRepository;
    @Mock
    private SystemSettingRepository settingRepository;
    @Mock
    private IdempotencyService idempotencyService;
    @Mock
    private SecurityPinService securityPinService;
    @Mock
    private BeneficiaryService beneficiaryService;
    @Mock
    private TransferLimitService transferLimitService;
    @Mock
    private LedgerPostingService ledgerPostingService;
    @Mock
    private FraudDetectionService fraudDetectionService;
    @Mock
    private AuditService auditService;
    @Mock
    private ApplicationEventPublisher eventPublisher;
    @Mock
    private TransactionRepository transactionRepository;
    @Mock
    private LedgerEntryRepository ledgerEntryRepository;

    private TransferService transferService;

    private User sender;
    private User receiver;
    private Account fromAccount;
    private Account toAccount;
    private Beneficiary beneficiary;

    @BeforeEach
    void setUp() {
        org.mockito.Mockito.lenient()
                .when(fraudDetectionService.evaluateTransfer(any(), any(), any(), any()))
                .thenReturn(FraudDetectionService.FraudEvaluation.clean());
        TransferTxProcessor txProcessor = new TransferTxProcessor(
                accountRepository,
                userRepository,
                profileRepository,
                settingRepository,
                idempotencyService,
                beneficiaryService,
                transferLimitService,
                ledgerPostingService,
                fraudDetectionService,
                eventPublisher
        );
        transferService = new TransferService(
                txProcessor,
                idempotencyService,
                securityPinService,
                ledgerPostingService,
                fraudDetectionService,
                auditService,
                transferLimitService,
                transactionRepository,
                ledgerEntryRepository,
                profileRepository
        );

        sender = new User("sender@example.com", "hash");
        sender.setStatus(UserStatus.ACTIVE);
        ReflectionTestUtils.setField(sender, "id", 1L);

        receiver = new User("receiver@example.com", "hash");
        receiver.setStatus(UserStatus.ACTIVE);
        ReflectionTestUtils.setField(receiver, "id", 2L);

        fromAccount = new Account(sender, "000112345671", "MTBK0000001", AccountType.SAVINGS, new BigDecimal("1000.00"));
        fromAccount.setStatus(AccountStatus.ACTIVE);
        fromAccount.setBalance(new BigDecimal("50000.00"));
        ReflectionTestUtils.setField(fromAccount, "id", 10L);
        ReflectionTestUtils.setField(fromAccount, "publicId", "from-pub-id");

        toAccount = new Account(receiver, "000176543219", "MTBK0000001", AccountType.SAVINGS, new BigDecimal("1000.00"));
        toAccount.setStatus(AccountStatus.ACTIVE);
        toAccount.setBalance(new BigDecimal("20000.00"));
        ReflectionTestUtils.setField(toAccount, "id", 20L);
        ReflectionTestUtils.setField(toAccount, "publicId", "to-pub-id");

        beneficiary = new Beneficiary(sender, "Receiver Name", "000176543219", "MTBK0000001", "Friend", Instant.now().minusSeconds(60));
        beneficiary.setStatus(BeneficiaryStatus.ACTIVE);
        ReflectionTestUtils.setField(beneficiary, "publicId", "ben-pub-id");
    }

    @Test
    void workedExampleTransferSucceedsAndPublishesTwoEvents() {
        String key = UUID.randomUUID().toString();
        CreateTransferRequest request = new CreateTransferRequest("from-pub-id", "ben-pub-id", null, "5000.00", "Rent", "Housing", "4829");

        when(idempotencyService.hashRequest(any())).thenReturn("hash-1");
        when(idempotencyService.findCachedResponse(eq(1L), eq(key), eq("hash-1"), eq(TransferResponse.class))).thenReturn(Optional.empty());
        when(userRepository.findById(1L)).thenReturn(Optional.of(sender));
        when(accountRepository.findIdByPublicIdAndUserId("from-pub-id", 1L)).thenReturn(Optional.of(10L));
        when(beneficiaryService.requireActiveBeneficiaryForTransfer(1L, "ben-pub-id")).thenReturn(beneficiary);
        when(accountRepository.findIdByAccountNumber("000176543219")).thenReturn(Optional.of(20L));
        when(accountRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(fromAccount));
        when(accountRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(toAccount));
        when(transferLimitService.resolveEffectiveLimits(1L)).thenReturn(new TransferLimitService.EffectiveLimits(
                new BigDecimal("100000.00"),
                new BigDecimal("200000.00"),
                new BigDecimal("1000000.00"),
                BigDecimal.ZERO,
                BigDecimal.ZERO
        ));
        when(ledgerPostingService.postBalancedMovement(any(), any(), any(), eq(TransactionType.INTERNAL_TRANSFER), eq(new BigDecimal("5000.00")), eq("Rent"), eq("Housing")))
                .thenAnswer(inv -> {
                    fromAccount.setBalance(new BigDecimal("45000.00"));
                    toAccount.setBalance(new BigDecimal("25000.00"));
                    Transaction tx = new Transaction("TXN-20261205-ABC1234567", fromAccount, toAccount, sender, TransactionType.INTERNAL_TRANSFER, new BigDecimal("5000.00"), "Rent");
                    tx.setCategory("Housing");
                    tx.transitionTo(TransactionStatus.COMPLETED);
                    ReflectionTestUtils.setField(tx, "publicId", "tx-pub-id");
                    ReflectionTestUtils.setField(tx, "createdAt", Instant.now());
                    return tx;
                });
        when(profileRepository.findByUserId(1L)).thenReturn(Optional.of(new CustomerProfile(sender, "Sender", "User", "9876543210")));
        when(profileRepository.findByUserId(2L)).thenReturn(Optional.of(new CustomerProfile(receiver, "Receiver", "User", "9876543211")));

        TransferResponse response = transferService.transfer(1L, key, request, "127.0.0.1");

        assertThat(response.amount()).isEqualTo("5000.00");
        assertThat(response.balanceAfter()).isEqualTo("45000.00");
        assertThat(response.status()).isEqualTo(TransactionStatus.COMPLETED);
        verify(eventPublisher, times(2)).publishEvent(any(TransactionCompletedEvent.class));
        verify(idempotencyService).storeResponse(eq(sender), eq(key), eq("hash-1"), eq(201), any());
    }

    @Test
    void insufficientFundsRecordsFailedAttemptAndThrows() {
        fromAccount.setBalance(new BigDecimal("1500.00"));
        CreateTransferRequest request = new CreateTransferRequest("from-pub-id", "ben-pub-id", null, "5000.00", "Payment", null, "4829");
        stubCommonTransferLookup(request, "key-1");

        assertThatThrownBy(() -> transferService.transfer(1L, UUID.randomUUID().toString(), request, "127.0.0.1"))
                .isInstanceOf(BankException.class)
                .extracting(e -> ((BankException) e).getErrorCode())
                .isEqualTo(ErrorCode.INSUFFICIENT_FUNDS);

        verify(ledgerPostingService).recordFailedAttempt(eq(10L), eq(20L), eq(1L), eq(TransactionType.INTERNAL_TRANSFER), eq(new BigDecimal("5000.00")), anyString(), eq("INSUFFICIENT_FUNDS"), anyString());
    }

    @Test
    void minimumBalanceBreachThrowsAndRecordsFailure() {
        fromAccount.setBalance(new BigDecimal("5500.00"));
        CreateTransferRequest request = new CreateTransferRequest("from-pub-id", "ben-pub-id", null, "5000.00", "Payment", null, "4829");
        stubCommonTransferLookup(request, "key-2");

        assertThatThrownBy(() -> transferService.transfer(1L, UUID.randomUUID().toString(), request, "127.0.0.1"))
                .isInstanceOf(BankException.class)
                .extracting(e -> ((BankException) e).getErrorCode())
                .isEqualTo(ErrorCode.MINIMUM_BALANCE_BREACH);

        verify(ledgerPostingService).recordFailedAttempt(eq(10L), eq(20L), eq(1L), eq(TransactionType.INTERNAL_TRANSFER), eq(new BigDecimal("5000.00")), anyString(), eq("MINIMUM_BALANCE_BREACH"), anyString());
    }

    @Test
    void frozenSourceAccountRejectsTransfer() {
        fromAccount.setStatus(AccountStatus.FROZEN);
        CreateTransferRequest request = new CreateTransferRequest("from-pub-id", "ben-pub-id", null, "500.00", "Payment", null, "4829");

        when(idempotencyService.hashRequest(any())).thenReturn("h-frozen");
        when(idempotencyService.findCachedResponse(anyLong(), anyString(), anyString(), eq(TransferResponse.class))).thenReturn(Optional.empty());
        when(userRepository.findById(1L)).thenReturn(Optional.of(sender));
        when(accountRepository.findIdByPublicIdAndUserId("from-pub-id", 1L)).thenReturn(Optional.of(10L));
        when(beneficiaryService.requireActiveBeneficiaryForTransfer(1L, "ben-pub-id")).thenReturn(beneficiary);
        when(accountRepository.findIdByAccountNumber("000176543219")).thenReturn(Optional.of(20L));
        when(accountRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(fromAccount));
        when(accountRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(toAccount));

        assertThatThrownBy(() -> transferService.transfer(1L, UUID.randomUUID().toString(), request, "127.0.0.1"))
                .isInstanceOf(BankException.class)
                .extracting(e -> ((BankException) e).getErrorCode())
                .isEqualTo(ErrorCode.ILLEGAL_ACCOUNT_STATE);

        verify(ledgerPostingService, never()).postBalancedMovement(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void closedDestinationAccountRejectsTransfer() {
        toAccount.setStatus(AccountStatus.CLOSED);
        CreateTransferRequest request = new CreateTransferRequest("from-pub-id", "ben-pub-id", null, "500.00", "Payment", null, "4829");

        when(idempotencyService.hashRequest(any())).thenReturn("h-closed");
        when(idempotencyService.findCachedResponse(anyLong(), anyString(), anyString(), eq(TransferResponse.class))).thenReturn(Optional.empty());
        when(userRepository.findById(1L)).thenReturn(Optional.of(sender));
        when(accountRepository.findIdByPublicIdAndUserId("from-pub-id", 1L)).thenReturn(Optional.of(10L));
        when(beneficiaryService.requireActiveBeneficiaryForTransfer(1L, "ben-pub-id")).thenReturn(beneficiary);
        when(accountRepository.findIdByAccountNumber("000176543219")).thenReturn(Optional.of(20L));
        when(accountRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(fromAccount));
        when(accountRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(toAccount));

        assertThatThrownBy(() -> transferService.transfer(1L, UUID.randomUUID().toString(), request, "127.0.0.1"))
                .isInstanceOf(BankException.class)
                .extracting(e -> ((BankException) e).getErrorCode())
                .isEqualTo(ErrorCode.ILLEGAL_ACCOUNT_STATE);
    }

    @Test
    void sameAccountTransferIsRejected() {
        CreateTransferRequest request = new CreateTransferRequest("from-pub-id", null, "000112345671", "500.00", "Self", null, "4829");

        when(idempotencyService.hashRequest(any())).thenReturn("h-same");
        when(idempotencyService.findCachedResponse(anyLong(), anyString(), anyString(), eq(TransferResponse.class))).thenReturn(Optional.empty());
        when(userRepository.findById(1L)).thenReturn(Optional.of(sender));
        when(accountRepository.findIdByPublicIdAndUserId("from-pub-id", 1L)).thenReturn(Optional.of(10L));
        when(accountRepository.findIdByAccountNumber("000112345671")).thenReturn(Optional.of(10L));

        assertThatThrownBy(() -> transferService.transfer(1L, UUID.randomUUID().toString(), request, "127.0.0.1"))
                .isInstanceOf(BankException.class)
                .extracting(e -> ((BankException) e).getErrorCode())
                .isEqualTo(ErrorCode.SAME_ACCOUNT_TRANSFER);
    }

    @Test
    void wrongPinAndLockedPinPropagateBeforeLockingAccounts() {
        CreateTransferRequest request = new CreateTransferRequest("from-pub-id", "ben-pub-id", null, "500.00", "Payment", null, "9999");

        when(idempotencyService.hashRequest(any())).thenReturn("h-pin");
        when(idempotencyService.findCachedResponse(anyLong(), anyString(), anyString(), eq(TransferResponse.class))).thenReturn(Optional.empty());
        doThrow(new BankException(HttpStatus.LOCKED, ErrorCode.PIN_LOCKED, "PIN locked"))
                .when(securityPinService).verifyPin(1L, "9999", "127.0.0.1");

        assertThatThrownBy(() -> transferService.transfer(1L, UUID.randomUUID().toString(), request, "127.0.0.1"))
                .isInstanceOf(BankException.class)
                .extracting(e -> ((BankException) e).getErrorCode())
                .isEqualTo(ErrorCode.PIN_LOCKED);

        verify(accountRepository, never()).findByIdForUpdate(any());
    }

    @Test
    void dailyLimitExceededRejectsTransfer() {
        CreateTransferRequest request = new CreateTransferRequest("from-pub-id", "ben-pub-id", null, "5000.00", "Payment", null, "4829");
        when(idempotencyService.hashRequest(any())).thenReturn("h-limit");
        when(idempotencyService.findCachedResponse(anyLong(), anyString(), anyString(), eq(TransferResponse.class))).thenReturn(Optional.empty());
        when(userRepository.findById(1L)).thenReturn(Optional.of(sender));
        when(accountRepository.findIdByPublicIdAndUserId("from-pub-id", 1L)).thenReturn(Optional.of(10L));
        when(beneficiaryService.requireActiveBeneficiaryForTransfer(1L, "ben-pub-id")).thenReturn(beneficiary);
        when(accountRepository.findIdByAccountNumber("000176543219")).thenReturn(Optional.of(20L));
        when(accountRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(fromAccount));
        when(accountRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(toAccount));
        when(transferLimitService.resolveEffectiveLimits(1L)).thenReturn(new TransferLimitService.EffectiveLimits(
                new BigDecimal("100000.00"),
                new BigDecimal("200000.00"),
                new BigDecimal("1000000.00"),
                new BigDecimal("196000.00"),
                new BigDecimal("196000.00")
        ));

        assertThatThrownBy(() -> transferService.transfer(1L, UUID.randomUUID().toString(), request, "127.0.0.1"))
                .isInstanceOf(BankException.class)
                .extracting(e -> ((BankException) e).getErrorCode())
                .isEqualTo(ErrorCode.TRANSFER_LIMIT_EXCEEDED);
    }

    @Test
    void beneficiaryCoolingPeriodBlocksTransfer() {
        CreateTransferRequest request = new CreateTransferRequest("from-pub-id", "ben-pub-id", null, "500.00", "Payment", null, "4829");
        when(idempotencyService.hashRequest(any())).thenReturn("h-cool");
        when(idempotencyService.findCachedResponse(anyLong(), anyString(), anyString(), eq(TransferResponse.class))).thenReturn(Optional.empty());
        when(userRepository.findById(1L)).thenReturn(Optional.of(sender));
        when(accountRepository.findIdByPublicIdAndUserId("from-pub-id", 1L)).thenReturn(Optional.of(10L));
        when(beneficiaryService.requireActiveBeneficiaryForTransfer(1L, "ben-pub-id"))
                .thenThrow(new BankException(HttpStatus.BAD_REQUEST, ErrorCode.ILLEGAL_ACCOUNT_STATE, "Beneficiary is in cooling period"));

        assertThatThrownBy(() -> transferService.transfer(1L, UUID.randomUUID().toString(), request, "127.0.0.1"))
                .isInstanceOf(BankException.class)
                .extracting(e -> ((BankException) e).getErrorCode())
                .isEqualTo(ErrorCode.ILLEGAL_ACCOUNT_STATE);

        verify(accountRepository, never()).findByIdForUpdate(any());
    }

    private void stubCommonTransferLookup(CreateTransferRequest request, String hash) {
        when(idempotencyService.hashRequest(any())).thenReturn(hash);
        when(idempotencyService.findCachedResponse(anyLong(), anyString(), anyString(), eq(TransferResponse.class))).thenReturn(Optional.empty());
        when(userRepository.findById(1L)).thenReturn(Optional.of(sender));
        when(accountRepository.findIdByPublicIdAndUserId("from-pub-id", 1L)).thenReturn(Optional.of(10L));
        when(beneficiaryService.requireActiveBeneficiaryForTransfer(1L, "ben-pub-id")).thenReturn(beneficiary);
        when(accountRepository.findIdByAccountNumber("000176543219")).thenReturn(Optional.of(20L));
        when(accountRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(fromAccount));
        when(accountRepository.findByIdForUpdate(20L)).thenReturn(Optional.of(toAccount));
        when(transferLimitService.resolveEffectiveLimits(1L)).thenReturn(new TransferLimitService.EffectiveLimits(
                new BigDecimal("100000.00"),
                new BigDecimal("200000.00"),
                new BigDecimal("1000000.00"),
                BigDecimal.ZERO,
                BigDecimal.ZERO
        ));
    }
}
