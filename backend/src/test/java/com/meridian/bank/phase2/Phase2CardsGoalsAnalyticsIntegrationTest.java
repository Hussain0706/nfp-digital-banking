package com.meridian.bank.phase2;

import com.meridian.bank.account.dto.AccountResponse;
import com.meridian.bank.account.dto.KycDecisionRequest;
import com.meridian.bank.account.dto.KycDocumentResponse;
import com.meridian.bank.account.dto.RevealAccountRequest;
import com.meridian.bank.account.dto.RevealAccountResponse;
import com.meridian.bank.account.entity.KycReviewStatus;
import com.meridian.bank.admin.dto.AdminDtos.ReconciliationResponse;
import com.meridian.bank.analytics.dto.SpendingAnalyticsDtos.SpendingAnalyticsResponse;
import com.meridian.bank.auth.dto.AuthTokenResponse;
import com.meridian.bank.auth.dto.LoginRequest;
import com.meridian.bank.auth.dto.RegisterRequest;
import com.meridian.bank.auth.dto.SetTransactionPinRequest;
import com.meridian.bank.auth.dto.VerifyOtpRequest;
import com.meridian.bank.auth.entity.Role;
import com.meridian.bank.auth.entity.RoleName;
import com.meridian.bank.auth.entity.User;
import com.meridian.bank.auth.entity.UserStatus;
import com.meridian.bank.auth.event.OtpEmailRequestedEvent;
import com.meridian.bank.auth.repository.RoleRepository;
import com.meridian.bank.auth.repository.UserRepository;
import com.meridian.bank.beneficiary.dto.BeneficiaryResponse;
import com.meridian.bank.beneficiary.dto.CreateBeneficiaryRequest;
import com.meridian.bank.beneficiary.entity.Beneficiary;
import com.meridian.bank.beneficiary.entity.BeneficiaryStatus;
import com.meridian.bank.beneficiary.repository.BeneficiaryRepository;
import com.meridian.bank.card.dto.CardDtos.CardResponse;
import com.meridian.bank.card.dto.CardDtos.IssueCardRequest;
import com.meridian.bank.card.dto.CardDtos.UpdateCardControlsRequest;
import com.meridian.bank.card.entity.CardStatus;
import com.meridian.bank.common.filter.RateLimitFilter;
import com.meridian.bank.goal.dto.SavingsGoalDtos.ContributeGoalRequest;
import com.meridian.bank.goal.dto.SavingsGoalDtos.CreateGoalRequest;
import com.meridian.bank.goal.dto.SavingsGoalDtos.SavingsGoalResponse;
import com.meridian.bank.goal.entity.SavingsGoalStatus;
import com.meridian.bank.notification.dto.NotificationPreferenceDtos.NotificationPreferenceItem;
import com.meridian.bank.notification.dto.NotificationPreferenceDtos.PreferenceUpdateEntry;
import com.meridian.bank.notification.dto.NotificationPreferenceDtos.UpdateNotificationPreferencesRequest;
import com.meridian.bank.transaction.dto.CashDeskRequest;
import com.meridian.bank.transaction.dto.TransactionSummaryResponse;
import com.meridian.bank.transfer.dto.CreateTransferRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "app.scheduler.enabled=false"
)
@Testcontainers
@ActiveProfiles("test")
@Import(Phase2CardsGoalsAnalyticsIntegrationTest.OtpConfig.class)
class Phase2CardsGoalsAnalyticsIntegrationTest {

    @Container
    @ServiceConnection
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.4")
            .withUrlParam("serverTimezone", "UTC");

    @TempDir
    static Path tempUploadDir;

    @DynamicPropertySource
    static void overrideProps(DynamicPropertyRegistry registry) {
        registry.add("app.storage.kyc-dir", () -> tempUploadDir.toString());
    }

    @MockitoBean
    private JavaMailSender javaMailSender;

    @LocalServerPort
    private int port;

    private RestTestClient restTestClient;

    @Autowired
    private OtpCapture otpCapture;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private BeneficiaryRepository beneficiaryRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private RateLimitFilter rateLimitFilter;

    @BeforeEach
    void setupClient() {
        restTestClient = RestTestClient.bindToServer()
                .baseUrl("http://localhost:" + port)
                .build();
        rateLimitFilter.clearBuckets();
    }

    @Test
    void cardsSavingsGoalsSpendingAnalyticsAndNotificationPreferencesWorkEndToEnd() {
        String empEmail = "emp-m12d-" + System.nanoTime() + "@example.com";
        seedStaff(empEmail, RoleName.EMPLOYEE);
        String empToken = login(empEmail, "Staff!2026Strong");

        String adminEmail = "admin-m12d-" + System.nanoTime() + "@example.com";
        seedStaff(adminEmail, RoleName.ADMIN);
        String adminToken = login(adminEmail, "Staff!2026Strong");

        String custAEmail = "cust-m12d-a-" + System.nanoTime() + "@example.com";
        CustomerSetup custA = createVerifiedFundedCustomer(custAEmail, "Dev", "Malhotra", empToken, "40000.00");

        String custBEmail = "cust-m12d-b-" + System.nanoTime() + "@example.com";
        CustomerSetup custB = createVerifiedFundedCustomer(custBEmail, "Tara", "Menon", empToken, "5000.00");

        // 1. Virtual Cards: issue, freeze, toggle channels, permanent block, and ownership check.
        CardResponse issued = restTestClient.post()
                .uri("/api/v1/cards")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .body(new IssueCardRequest(custA.accountPublicId, "Travel Virtual Card", "30000.00"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(CardResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(issued).isNotNull();
        assertThat(issued.cardNumberMasked()).startsWith("4582 **** **** ");
        assertThat(issued.status()).isEqualTo(CardStatus.ACTIVE);

        CardResponse frozen = restTestClient.patch()
                .uri("/api/v1/cards/" + issued.publicId() + "/controls")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .body(new UpdateCardControlsRequest(CardStatus.FROZEN, "15000.00", false, true, true))
                .exchange()
                .expectStatus().isOk()
                .expectBody(CardResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(frozen.status()).isEqualTo(CardStatus.FROZEN);
        assertThat(frozen.dailyLimit()).isEqualTo("15000.00");
        assertThat(frozen.onlinePaymentsEnabled()).isFalse();
        assertThat(frozen.internationalEnabled()).isTrue();

        restTestClient.patch()
                .uri("/api/v1/cards/" + issued.publicId() + "/controls")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custB.token)
                .body(new UpdateCardControlsRequest(CardStatus.ACTIVE, null, null, null, null))
                .exchange()
                .expectStatus().isNotFound();

        restTestClient.patch()
                .uri("/api/v1/cards/" + issued.publicId() + "/controls")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .body(new UpdateCardControlsRequest(CardStatus.BLOCKED, null, null, null, null))
                .exchange()
                .expectStatus().isOk();

        // Permanently blocked card cannot be reactivated.
        restTestClient.patch()
                .uri("/api/v1/cards/" + issued.publicId() + "/controls")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .body(new UpdateCardControlsRequest(CardStatus.ACTIVE, null, null, null, null))
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.CONFLICT);

        // 2. Savings Goals: create, idempotent contribute, complete, and release-cancel.
        SavingsGoalResponse goal1 = restTestClient.post()
                .uri("/api/v1/savings-goals")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .body(new CreateGoalRequest(custA.accountPublicId, "Emergency Fund", "10000.00", LocalDate.now().plusMonths(6)))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(SavingsGoalResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(goal1).isNotNull();
        assertThat(goal1.status()).isEqualTo(SavingsGoalStatus.ACTIVE);

        String contribKey = UUID.randomUUID().toString();
        SavingsGoalResponse afterFirst = restTestClient.post()
                .uri("/api/v1/savings-goals/" + goal1.publicId() + "/contribute")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .header("Idempotency-Key", contribKey)
                .body(new ContributeGoalRequest("6000.00", "4829"))
                .exchange()
                .expectStatus().isOk()
                .expectBody(SavingsGoalResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(afterFirst.currentAmount()).isEqualTo("6000.00");
        assertThat(afterFirst.progressPercent()).isEqualTo(60.0);
        assertThat(fetchPrimaryBalance(custA.token)).isEqualTo("34000.00");

        // Idempotent replay does not debit a second time.
        restTestClient.post()
                .uri("/api/v1/savings-goals/" + goal1.publicId() + "/contribute")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .header("Idempotency-Key", contribKey)
                .body(new ContributeGoalRequest("6000.00", "4829"))
                .exchange()
                .expectStatus().isOk();
        assertThat(fetchPrimaryBalance(custA.token)).isEqualTo("34000.00");

        SavingsGoalResponse completedGoal = restTestClient.post()
                .uri("/api/v1/savings-goals/" + goal1.publicId() + "/contribute")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .body(new ContributeGoalRequest("4000.00", "4829"))
                .exchange()
                .expectStatus().isOk()
                .expectBody(SavingsGoalResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(completedGoal.status()).isEqualTo(SavingsGoalStatus.COMPLETED);
        assertThat(fetchPrimaryBalance(custA.token)).isEqualTo("30000.00");

        SavingsGoalResponse goal2 = restTestClient.post()
                .uri("/api/v1/savings-goals")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .body(new CreateGoalRequest(custA.accountPublicId, "Vacation", "5000.00", null))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(SavingsGoalResponse.class)
                .returnResult()
                .getResponseBody();
        restTestClient.post()
                .uri("/api/v1/savings-goals/" + goal2.publicId() + "/contribute")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .body(new ContributeGoalRequest("2000.00", "4829"))
                .exchange()
                .expectStatus().isOk();
        assertThat(fetchPrimaryBalance(custA.token)).isEqualTo("28000.00");

        SavingsGoalResponse released = restTestClient.delete()
                .uri("/api/v1/savings-goals/" + goal2.publicId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .exchange()
                .expectStatus().isOk()
                .expectBody(SavingsGoalResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(released.status()).isEqualTo(SavingsGoalStatus.CANCELLED);
        assertThat(fetchPrimaryBalance(custA.token)).isEqualTo("30000.00");

        // 3. Spending Analytics after a transfer to Customer B.
        BeneficiaryResponse ben = restTestClient.post()
                .uri("/api/v1/beneficiaries")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .body(new CreateBeneficiaryRequest("Tara Menon", custB.accountNumber, "MTBK0000001", "Tara"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(BeneficiaryResponse.class)
                .returnResult()
                .getResponseBody();
        Beneficiary benEntity = beneficiaryRepository.findByPublicIdAndUserIdAndDeletedFalse(ben.publicId(), custA.userId).orElseThrow();
        benEntity.setStatus(BeneficiaryStatus.ACTIVE);
        benEntity.setActiveAfter(Instant.now().minusSeconds(60));
        beneficiaryRepository.save(benEntity);

        restTestClient.post()
                .uri("/api/v1/transfers")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .body(new CreateTransferRequest(custA.accountPublicId, ben.publicId(), null, "3000.00", "Hotel booking", "Travel", "4829"))
                .exchange()
                .expectStatus().isCreated();

        SpendingAnalyticsResponse analytics = restTestClient.get()
                .uri("/api/v1/analytics/spending?months=6")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .exchange()
                .expectStatus().isOk()
                .expectBody(SpendingAnalyticsResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(analytics).isNotNull();
        assertThat(analytics.monthlyIncomeVsExpense()).hasSize(6);
        assertThat(analytics.categories()).anyMatch(c -> "Travel".equals(c.category()));
        assertThat(analytics.topPayees()).anyMatch(p -> "Tara Menon".equals(p.recipientLabel()) && "3000.00".equals(p.totalAmount()));

        // 4. Notification Preferences.
        List<NotificationPreferenceItem> updatedPrefs = restTestClient.put()
                .uri("/api/v1/notifications/preferences")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .body(new UpdateNotificationPreferencesRequest(List.of(
                        new PreferenceUpdateEntry("TRANSACTION_POSTED", true, false)
                )))
                .exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<List<NotificationPreferenceItem>>() {})
                .returnResult()
                .getResponseBody();
        assertThat(updatedPrefs)
                .anyMatch(p -> "TRANSACTION_POSTED".equals(p.eventType()) && p.inAppEnabled() && !p.emailEnabled());

        // 5. Global ledger reconciliation confirms 0.00 across SAVINGS + CASH_SETTLEMENT + SAVINGS_GOAL_POOL.
        ReconciliationResponse recon = restTestClient.get()
                .uri("/api/v1/admin/reconciliation")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody(ReconciliationResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(recon).isNotNull();
        assertThat(recon.balanced()).isTrue();
        assertThat(recon.totalAllAccountBalances()).isEqualTo("0.00");
    }

    private String fetchPrimaryBalance(String token) {
        List<AccountResponse> accounts = restTestClient.get()
                .uri("/api/v1/accounts")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<List<AccountResponse>>() {})
                .returnResult()
                .getResponseBody();
        return accounts.get(0).balance();
    }

    private record CustomerSetup(Long userId, String userPublicId, String token, String accountPublicId, String accountNumber) {
    }

    private CustomerSetup createVerifiedFundedCustomer(String email, String first, String last, String empToken, String deposit) {
        restTestClient.post()
                .uri("/api/v1/auth/register")
                .body(new RegisterRequest(first, last, email, "+919876543210", "Strong!2026Pass"))
                .exchange()
                .expectStatus().isCreated();

        restTestClient.post()
                .uri("/api/v1/auth/verify-otp")
                .body(new VerifyOtpRequest(email, otpCapture.getOtp(email)))
                .exchange()
                .expectStatus().isOk();

        String token = login(email, "Strong!2026Pass");
        User user = userRepository.findByEmailIgnoreCaseAndDeletedFalse(email).orElseThrow();

        restTestClient.post()
                .uri("/api/v1/security/pin")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .body(new SetTransactionPinRequest("4829", null))
                .exchange()
                .expectStatus().isOk();

        MultiValueMap<String, Object> multipart = new LinkedMultiValueMap<>();
        multipart.add("documentType", "IDENTITY_CARD");
        multipart.add("documentNumberMasked", "XXXX1234");
        ByteArrayResource pngBytes = new ByteArrayResource(new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00}) {
            @Override
            public String getFilename() {
                return "kyc.png";
            }
        };
        HttpHeaders fh = new HttpHeaders();
        fh.setContentType(MediaType.IMAGE_PNG);
        multipart.add("file", new HttpEntity<>(pngBytes, fh));

        KycDocumentResponse doc = restTestClient.post()
                .uri("/api/v1/kyc/documents")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(multipart)
                .exchange()
                .expectStatus().isCreated()
                .expectBody(KycDocumentResponse.class)
                .returnResult()
                .getResponseBody();

        restTestClient.patch()
                .uri("/api/v1/employee/kyc/" + doc.publicId() + "/decision")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + empToken)
                .body(new KycDecisionRequest(KycReviewStatus.APPROVED, "Verified"))
                .exchange()
                .expectStatus().isOk();

        List<AccountResponse> accounts = restTestClient.get()
                .uri("/api/v1/accounts")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<List<AccountResponse>>() {})
                .returnResult()
                .getResponseBody();
        String acctPubId = accounts.get(0).publicId();

        RevealAccountResponse revealed = restTestClient.post()
                .uri("/api/v1/accounts/" + acctPubId + "/reveal")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .body(new RevealAccountRequest("4829"))
                .exchange()
                .expectStatus().isOk()
                .expectBody(RevealAccountResponse.class)
                .returnResult()
                .getResponseBody();

        restTestClient.post()
                .uri("/api/v1/transactions/deposit")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .body(new CashDeskRequest(acctPubId, deposit, "Initial funding", "Funding"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(TransactionSummaryResponse.class);

        return new CustomerSetup(user.getId(), user.getPublicId(), token, acctPubId, revealed.accountNumber());
    }

    private void seedStaff(String email, RoleName roleName) {
        if (userRepository.existsByEmailIgnoreCase(email)) {
            return;
        }
        Role role = roleRepository.findByName(roleName).orElseThrow();
        User u = new User(email, passwordEncoder.encode("Staff!2026Strong"));
        u.setStatus(UserStatus.ACTIVE);
        u.addRole(role);
        userRepository.saveAndFlush(u);
    }

    private String login(String email, String password) {
        AuthTokenResponse res = restTestClient.post()
                .uri("/api/v1/auth/login")
                .body(new LoginRequest(email, password))
                .exchange()
                .expectStatus().isOk()
                .expectBody(AuthTokenResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(res).isNotNull();
        return res.accessToken();
    }

    @TestConfiguration
    static class OtpConfig {
        @Bean
        OtpCapture otpCapture() {
            return new OtpCapture();
        }
    }

    static class OtpCapture {
        private final Map<String, String> otps = new ConcurrentHashMap<>();

        @EventListener
        public void onOtp(OtpEmailRequestedEvent event) {
            otps.put(event.recipientEmail().toLowerCase(), event.otpCode());
        }

        public String getOtp(String email) {
            return otps.get(email.toLowerCase());
        }
    }
}
