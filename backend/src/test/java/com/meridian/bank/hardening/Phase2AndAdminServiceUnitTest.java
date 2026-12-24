package com.meridian.bank.hardening;

import com.meridian.bank.account.entity.Account;
import com.meridian.bank.account.entity.AccountStatus;
import com.meridian.bank.account.entity.AccountType;
import com.meridian.bank.account.repository.AccountRepository;
import com.meridian.bank.admin.dto.AdminDtos.ReconciliationResponse;
import com.meridian.bank.admin.service.AuditService;
import com.meridian.bank.admin.service.ReconciliationService;
import com.meridian.bank.auth.entity.User;
import com.meridian.bank.auth.repository.UserRepository;
import com.meridian.bank.card.dto.CardDtos.IssueCardRequest;
import com.meridian.bank.card.entity.CardStatus;
import com.meridian.bank.card.entity.VirtualCard;
import com.meridian.bank.card.repository.VirtualCardRepository;
import com.meridian.bank.card.service.CardService;
import com.meridian.bank.common.exception.BankException;
import com.meridian.bank.common.exception.ErrorCode;
import com.meridian.bank.notification.dto.NotificationPreferenceDtos.PreferenceUpdateEntry;
import com.meridian.bank.notification.dto.NotificationPreferenceDtos.UpdateNotificationPreferencesRequest;
import com.meridian.bank.notification.repository.NotificationPreferenceRepository;
import com.meridian.bank.notification.repository.NotificationRepository;
import com.meridian.bank.notification.service.NotificationService;
import com.meridian.bank.transaction.repository.LedgerEntryRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class Phase2AndAdminServiceUnitTest {

    @Mock
    private AccountRepository accountRepository;
    @Mock
    private LedgerEntryRepository ledgerEntryRepository;
    @Mock
    private VirtualCardRepository cardRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private AuditService auditService;
    @Mock
    private NotificationRepository notificationRepository;
    @Mock
    private NotificationPreferenceRepository preferenceRepository;

    @Test
    void reconciliationFlagsImbalanceWhenStoredAndLedgerBalancesDiverge() {
        ReconciliationService service = new ReconciliationService(accountRepository, ledgerEntryRepository);
        User owner = new User("owner@example.com", "hash");
        Account drifted = new Account(owner, "100100000001", "MTBK0000001", AccountType.SAVINGS, new BigDecimal("1000.00"));
        ReflectionTestUtils.setField(drifted, "id", 1L);
        ReflectionTestUtils.setField(drifted, "publicId", "acc-pub-1");
        drifted.setBalance(new BigDecimal("5000.00"));

        when(ledgerEntryRepository.sumCompletedDebits()).thenReturn(new BigDecimal("1000.00"));
        when(ledgerEntryRepository.sumCompletedCredits()).thenReturn(new BigDecimal("1000.00"));
        when(ledgerEntryRepository.findUnbalancedCompletedTransactionIds()).thenReturn(List.of());
        when(ledgerEntryRepository.computeNetBalanceGroupedByAccountId())
                .thenReturn(List.<Object[]>of(new Object[]{1L, new BigDecimal("4500.00")}));
        when(accountRepository.findAll()).thenReturn(List.of(drifted));

        ReconciliationResponse response = service.runReconciliation();
        assertThat(response.balanced()).isFalse();
        assertThat(response.mismatchedAccountCount()).isEqualTo(1);
        assertThat(response.accountMismatches().get(0).difference()).isEqualTo("500.00");
    }

    @Test
    void cardServiceEnforcesCardCapLimitBoundsAndFrozenAccountRejection() {
        CardService cardService = new CardService(cardRepository, accountRepository, userRepository, auditService);

        when(cardRepository.countByUserIdAndStatusNot(1L, CardStatus.BLOCKED)).thenReturn(3L);
        assertThatThrownBy(() -> cardService.issueCard(1L, new IssueCardRequest("acc-1", "Travel", "10000.00"), "127.0.0.1"))
                .isInstanceOf(BankException.class)
                .extracting(ex -> ((BankException) ex).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);

        User owner = new User("owner@example.com", "hash");
        Account frozen = new Account(owner, "100100000002", "MTBK0000001", AccountType.SAVINGS, new BigDecimal("1000.00"));
        frozen.setStatus(AccountStatus.FROZEN);
        when(cardRepository.countByUserIdAndStatusNot(1L, CardStatus.BLOCKED)).thenReturn(0L);
        when(userRepository.findById(1L)).thenReturn(Optional.of(owner));
        when(accountRepository.findByPublicIdAndUserId("acc-2", 1L)).thenReturn(Optional.of(frozen));

        assertThatThrownBy(() -> cardService.issueCard(1L, new IssueCardRequest("acc-2", "Travel", "10000.00"), "127.0.0.1"))
                .isInstanceOf(BankException.class)
                .extracting(ex -> ((BankException) ex).getErrorCode())
                .isEqualTo(ErrorCode.ILLEGAL_ACCOUNT_STATE);

        Account active = new Account(owner, "100100000003", "MTBK0000001", AccountType.SAVINGS, new BigDecimal("1000.00"));
        active.setStatus(AccountStatus.ACTIVE);
        when(accountRepository.findByPublicIdAndUserId("acc-3", 1L)).thenReturn(Optional.of(active));
        assertThatThrownBy(() -> cardService.issueCard(1L, new IssueCardRequest("acc-3", "Travel", "500.00"), "127.0.0.1"))
                .isInstanceOf(BankException.class)
                .extracting(ex -> ((BankException) ex).getStatus())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void notificationServiceRejectsUnsupportedEventType() {
        NotificationService service = new NotificationService(notificationRepository, preferenceRepository, userRepository);
        User owner = new User("owner@example.com", "hash");
        when(userRepository.findById(1L)).thenReturn(Optional.of(owner));

        assertThatThrownBy(() -> service.updatePreferences(
                1L,
                new UpdateNotificationPreferencesRequest(List.of(new PreferenceUpdateEntry("UNKNOWN_EVENT", true, true)))
        ))
                .isInstanceOf(BankException.class)
                .extracting(ex -> ((BankException) ex).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_ERROR);
    }

    @Test
    void virtualCardDomainUpdatesChannelsOnlyWhenSpecified() {
        User owner = new User("owner@example.com", "hash");
        Account active = new Account(owner, "100100000004", "MTBK0000001", AccountType.SAVINGS, new BigDecimal("1000.00"));
        VirtualCard card = new VirtualCard(owner, active, "Daily", "4582 **** **** 1234", "1234", 12, 2030, new BigDecimal("20000.00"));

        card.updateControls(CardStatus.FROZEN, new BigDecimal("12000.00"), false, null, true);
        assertThat(card.getStatus()).isEqualTo(CardStatus.FROZEN);
        assertThat(card.getDailyLimit()).isEqualByComparingTo("12000.00");
        assertThat(card.isOnlinePaymentsEnabled()).isFalse();
        assertThat(card.isContactlessEnabled()).isTrue();
        assertThat(card.isInternationalEnabled()).isTrue();
    }
}
