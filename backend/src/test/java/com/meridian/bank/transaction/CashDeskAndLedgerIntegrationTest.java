package com.meridian.bank.transaction;

import com.meridian.bank.account.dto.AccountResponse;
import com.meridian.bank.account.dto.KycDecisionRequest;
import com.meridian.bank.account.dto.KycDocumentResponse;
import com.meridian.bank.account.entity.KycReviewStatus;
import com.meridian.bank.auth.dto.AuthTokenResponse;
import com.meridian.bank.auth.dto.LoginRequest;
import com.meridian.bank.auth.dto.RegisterRequest;
import com.meridian.bank.auth.dto.VerifyOtpRequest;
import com.meridian.bank.auth.entity.Role;
import com.meridian.bank.auth.entity.RoleName;
import com.meridian.bank.auth.entity.User;
import com.meridian.bank.auth.entity.UserStatus;
import com.meridian.bank.auth.event.OtpEmailRequestedEvent;
import com.meridian.bank.auth.repository.RoleRepository;
import com.meridian.bank.auth.repository.UserRepository;
import com.meridian.bank.common.filter.RateLimitFilter;
import com.meridian.bank.transaction.dto.CashDeskRequest;
import com.meridian.bank.transaction.dto.DashboardResponse;
import com.meridian.bank.transaction.dto.TransactionSummaryResponse;
import com.meridian.bank.transaction.entity.LedgerEntry;
import com.meridian.bank.transaction.entity.LedgerEntryType;
import com.meridian.bank.transaction.entity.Transaction;
import com.meridian.bank.transaction.entity.TransactionStatus;
import com.meridian.bank.transaction.repository.LedgerEntryRepository;
import com.meridian.bank.transaction.repository.TransactionRepository;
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

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@ActiveProfiles("test")
@Import(CashDeskAndLedgerIntegrationTest.OtpConfig.class)
class CashDeskAndLedgerIntegrationTest {

    @Container
    @ServiceConnection
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.4");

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
    private PasswordEncoder passwordEncoder;

    @Autowired
    private RateLimitFilter rateLimitFilter;

    @Autowired
    private TransactionRepository transactionRepository;

    @Autowired
    private LedgerEntryRepository ledgerEntryRepository;

    @TestConfiguration
    static class OtpConfig {
        @Bean
        OtpCapture cashDeskOtpCapture() {
            return new OtpCapture();
        }
    }

    static class OtpCapture {
        private final Map<String, String> codes = new ConcurrentHashMap<>();

        @EventListener
        public void onOtp(OtpEmailRequestedEvent event) {
            codes.put(event.recipientEmail().toLowerCase(), event.otpCode());
        }

        String get(String email) {
            return codes.get(email.toLowerCase());
        }
    }

    @BeforeEach
    void setup() {
        restTestClient = RestTestClient.bindToServer()
                .baseUrl("http://localhost:" + port)
                .build();
        rateLimitFilter.clearBuckets();
    }

    // Proves deposits & withdrawals write balanced double-entry ledger rows, enforce idempotency & minimum balance, and populate Dashboard metrics.
    @Test
    void depositAndWithdrawalMaintainBalancedLedgerAndDashboardSummary() {
        String customerToken = registerAndActivateCustomer("ledger.cust@example.com", "Meridian!2026Ledg");
        List<AccountResponse> accounts = restTestClient.get()
                .uri("/api/v1/accounts")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<List<AccountResponse>>() {})
                .returnResult()
                .getResponseBody();
        assertThat(accounts).isNotNull().hasSize(1);
        String accountPublicId = accounts.get(0).publicId();

        // Deposit ₹5,000.00 with Idempotency-Key.
        String depositKey = UUID.randomUUID().toString();
        TransactionSummaryResponse depositRes = restTestClient.post()
                .uri("/api/v1/transactions/deposit")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                .header("Idempotency-Key", depositKey)
                .body(new CashDeskRequest(accountPublicId, "5000.00", "Initial demo deposit", "Cash Desk"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(TransactionSummaryResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(depositRes).isNotNull();
        assertThat(depositRes.balanceAfter()).isEqualTo("5000.00");
        assertThat(depositRes.reference()).startsWith("TXN-");

        // Replaying the same Idempotency-Key + same body returns cached result without double credit.
        TransactionSummaryResponse replay = restTestClient.post()
                .uri("/api/v1/transactions/deposit")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                .header("Idempotency-Key", depositKey)
                .body(new CashDeskRequest(accountPublicId, "5000.00", "Initial demo deposit", "Cash Desk"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(TransactionSummaryResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(replay).isNotNull();
        assertThat(replay.reference()).isEqualTo(depositRes.reference());

        // Same key with different body returns 422 Unprocessable Content / Entity.
        restTestClient.post()
                .uri("/api/v1/transactions/deposit")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                .header("Idempotency-Key", depositKey)
                .body(new CashDeskRequest(accountPublicId, "9000.00", "Initial demo deposit", "Cash Desk"))
                .exchange()
                .expectStatus().isEqualTo(422);

        // Withdrawal of ₹4,500.00 must fail (minimum balance ₹1,000.00) and record a FAILED attempt.
        restTestClient.post()
                .uri("/api/v1/transactions/withdraw")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .body(new CashDeskRequest(accountPublicId, "4500.00", "Too large withdrawal", "ATM Cash"))
                .exchange()
                .expectStatus().isBadRequest();

        // Valid withdrawal of ₹2,000.00 leaves ₹3,000.00.
        TransactionSummaryResponse withdrawRes = restTestClient.post()
                .uri("/api/v1/transactions/withdraw")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .body(new CashDeskRequest(accountPublicId, "2000.00", "ATM withdrawal", "ATM Cash"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(TransactionSummaryResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(withdrawRes).isNotNull();
        assertThat(withdrawRes.balanceAfter()).isEqualTo("3000.00");

        // Verify double-entry ledger invariant for the deposit transaction.
        Transaction depositTx = transactionRepository.findByReference(depositRes.reference()).orElseThrow();
        List<LedgerEntry> entries = ledgerEntryRepository.findByTransactionIdOrderByIdAsc(depositTx.getId());
        assertThat(entries).hasSize(2);
        BigDecimal debits = entries.stream()
                .filter(e -> e.getEntryType() == LedgerEntryType.DEBIT)
                .map(LedgerEntry::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal credits = entries.stream()
                .filter(e -> e.getEntryType() == LedgerEntryType.CREDIT)
                .map(LedgerEntry::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(debits).isEqualByComparingTo(credits);

        // Verify FAILED attempt was audited in transactions table.
        assertThat(transactionRepository.findAll())
                .anyMatch(t -> t.getStatus() == TransactionStatus.FAILED);

        // Verify Dashboard API totals and charts.
        DashboardResponse dashboard = restTestClient.get()
                .uri("/api/v1/dashboard")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody(DashboardResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(dashboard).isNotNull();
        assertThat(dashboard.totalDeposits()).isEqualTo("5000.00");
        assertThat(dashboard.totalWithdrawals()).isEqualTo("2000.00");
        assertThat(dashboard.netThisMonth()).isEqualTo("3000.00");
        assertThat(dashboard.recentTransactions()).hasSize(2);
    }

    private String registerAndActivateCustomer(String email, String password) {
        restTestClient.post()
                .uri("/api/v1/auth/register")
                .body(new RegisterRequest("Meera", "Iyer", email, "+919876543219", password))
                .exchange()
                .expectStatus().isCreated();
        restTestClient.post()
                .uri("/api/v1/auth/verify-otp")
                .body(new VerifyOtpRequest(email, otpCapture.get(email)))
                .exchange()
                .expectStatus().isOk();
        AuthTokenResponse customerLogin = restTestClient.post()
                .uri("/api/v1/auth/login")
                .body(new LoginRequest(email, password))
                .exchange()
                .expectStatus().isOk()
                .expectBody(AuthTokenResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(customerLogin).isNotNull();

        byte[] png = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("documentType", "IDENTITY_CARD");
        body.add("documentNumberMasked", "DOC-XXXX-9102");
        HttpHeaders fh = new HttpHeaders();
        fh.setContentType(MediaType.IMAGE_PNG);
        body.add("file", new HttpEntity<>(new ByteArrayResource(png) {
            @Override
            public String getFilename() {
                return "kyc.png";
            }
        }, fh));

        KycDocumentResponse doc = restTestClient.post()
                .uri("/api/v1/kyc/documents")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerLogin.accessToken())
                .body(body)
                .exchange()
                .expectStatus().isCreated()
                .expectBody(KycDocumentResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(doc).isNotNull();

        Role empRole = roleRepository.findByName(RoleName.EMPLOYEE).orElseThrow();
        User emp = new User("emp.cashdesk@meridianbank.example.com", passwordEncoder.encode("Employee!2026Cash"));
        emp.setStatus(UserStatus.ACTIVE);
        emp.addRole(empRole);
        userRepository.saveAndFlush(emp);

        AuthTokenResponse empLogin = restTestClient.post()
                .uri("/api/v1/auth/login")
                .body(new LoginRequest("emp.cashdesk@meridianbank.example.com", "Employee!2026Cash"))
                .exchange()
                .expectStatus().isOk()
                .expectBody(AuthTokenResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(empLogin).isNotNull();

        restTestClient.patch()
                .uri("/api/v1/employee/kyc/" + doc.publicId() + "/decision")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + empLogin.accessToken())
                .body(new KycDecisionRequest(KycReviewStatus.APPROVED, "Verified for cash desk"))
                .exchange()
                .expectStatus().isOk();

        return customerLogin.accessToken();
    }
}
