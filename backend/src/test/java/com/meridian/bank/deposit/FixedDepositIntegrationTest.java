package com.meridian.bank.deposit;

import com.meridian.bank.account.dto.AccountResponse;
import com.meridian.bank.account.dto.KycDecisionRequest;
import com.meridian.bank.account.dto.KycDocumentResponse;
import com.meridian.bank.account.entity.KycReviewStatus;
import com.meridian.bank.admin.dto.AdminDtos.ReconciliationResponse;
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
import com.meridian.bank.common.filter.RateLimitFilter;
import com.meridian.bank.deposit.dto.FixedDepositDtos.FixedDepositResponse;
import com.meridian.bank.deposit.dto.FixedDepositDtos.OpenFixedDepositRequest;
import com.meridian.bank.deposit.entity.FixedDepositStatus;
import com.meridian.bank.deposit.service.FixedDepositService;
import com.meridian.bank.transaction.dto.CashDeskRequest;
import com.meridian.bank.transaction.dto.TransactionSummaryResponse;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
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
import java.sql.Date;
import java.time.LocalDate;
import java.time.ZoneId;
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
@Import(FixedDepositIntegrationTest.OtpConfig.class)
class FixedDepositIntegrationTest {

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
    private FixedDepositService fixedDepositService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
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
    void fixedDepositBookingAccrualEarlyClosureAutoMaturityAndReconciliationWork() {
        String empEmail = "emp-m12c-" + System.nanoTime() + "@example.com";
        seedStaff(empEmail, RoleName.EMPLOYEE);
        String empToken = login(empEmail, "Staff!2026Strong");

        String adminEmail = "admin-m12c-" + System.nanoTime() + "@example.com";
        seedStaff(adminEmail, RoleName.ADMIN);
        String adminToken = login(adminEmail, "Staff!2026Strong");

        String custAEmail = "cust-m12c-a-" + System.nanoTime() + "@example.com";
        CustomerSetup custA = createVerifiedFundedCustomer(custAEmail, "Ananya", "Sharma", empToken, "40000.00");

        String custBEmail = "cust-m12c-b-" + System.nanoTime() + "@example.com";
        CustomerSetup custB = createVerifiedFundedCustomer(custBEmail, "Kabir", "Verma", empToken, "5000.00");

        // 1. Open ₹25,000 FD @ 7.25% for 12 months with Idempotency-Key replay check.
        String idemKey = UUID.randomUUID().toString();
        OpenFixedDepositRequest openReq = new OpenFixedDepositRequest(custA.accountPublicId, "25000.00", 12, "4829");
        FixedDepositResponse fd1 = restTestClient.post()
                .uri("/api/v1/deposits/fixed")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .header("Idempotency-Key", idemKey)
                .body(openReq)
                .exchange()
                .expectStatus().isCreated()
                .expectBody(FixedDepositResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(fd1).isNotNull();
        assertThat(fd1.interestRate()).isEqualTo("7.25");
        assertThat(fd1.maturityAmount()).isEqualTo("26812.50");
        assertThat(fd1.status()).isEqualTo(FixedDepositStatus.ACTIVE);
        assertThat(fetchPrimaryBalance(custA.token)).isEqualTo("15000.00");

        // Idempotent replay returns same FD without second debit.
        FixedDepositResponse fd1Replay = restTestClient.post()
                .uri("/api/v1/deposits/fixed")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .header("Idempotency-Key", idemKey)
                .body(openReq)
                .exchange()
                .expectStatus().isCreated()
                .expectBody(FixedDepositResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(fd1Replay.publicId()).isEqualTo(fd1.publicId());
        assertThat(fetchPrimaryBalance(custA.token)).isEqualTo("15000.00");

        // Minimum balance breach check (₹14,500 leaves ₹500 < ₹1,000 minimum balance).
        restTestClient.post()
                .uri("/api/v1/deposits/fixed")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .body(new OpenFixedDepositRequest(custA.accountPublicId, "14500.00", 6, "4829"))
                .exchange()
                .expectStatus().isBadRequest();

        // Ownership enforcement: Customer B cannot close Customer A's FD.
        restTestClient.post()
                .uri("/api/v1/deposits/fixed/" + fd1.publicId() + "/close")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custB.token)
                .exchange()
                .expectStatus().isNotFound();

        // 2. Run daily interest accrual twice on the same day -> accrues once (₹4.97) without doubling.
        assertThat(fixedDepositService.runInterestAccrual()).isEqualTo(1);
        assertThat(fixedDepositService.runInterestAccrual()).isEqualTo(1);

        // 3. Premature closure returns principal ₹25,000 + penalized interest (₹4.28).
        FixedDepositResponse closedEarly = restTestClient.post()
                .uri("/api/v1/deposits/fixed/" + fd1.publicId() + "/close")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .exchange()
                .expectStatus().isOk()
                .expectBody(FixedDepositResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(closedEarly).isNotNull();
        assertThat(closedEarly.status()).isEqualTo(FixedDepositStatus.CLOSED_EARLY);
        assertThat(closedEarly.accruedInterest()).isEqualTo("4.28");
        assertThat(fetchPrimaryBalance(custA.token)).isEqualTo("40004.28");

        // 4. Book a 2nd FD (₹10,000 @ 6.75% for 6 months), simulate maturity date reached -> auto maturity settlement!
        FixedDepositResponse fd2 = restTestClient.post()
                .uri("/api/v1/deposits/fixed")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .body(new OpenFixedDepositRequest(custA.accountPublicId, "10000.00", 6, "4829"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(FixedDepositResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(fd2.maturityAmount()).isEqualTo("10337.50");
        assertThat(fetchPrimaryBalance(custA.token)).isEqualTo("30004.28");

        LocalDate todayIst = LocalDate.now(ZoneId.of("Asia/Kolkata"));
        jdbcTemplate.update(
                "UPDATE fixed_deposits SET maturity_date = ? WHERE public_id = ?",
                Date.valueOf(todayIst),
                fd2.publicId()
        );
        fixedDepositService.runInterestAccrual();
        assertThat(fetchPrimaryBalance(custA.token)).isEqualTo("40341.78");

        // 5. Global ledger reconciliation confirms zero imbalance across SAVINGS, FD_PRINCIPAL_POOL, INTEREST_EXPENSE, CASH_SETTLEMENT.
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
        assertThat(recon.mismatchedAccountCount()).isZero();
        assertThat(recon.unbalancedTransactionCount()).isZero();
        assertThat(recon.debitCreditDifference()).isEqualTo("0.00");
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

    private record CustomerSetup(Long userId, String userPublicId, String token, String accountPublicId) {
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

        restTestClient.post()
                .uri("/api/v1/transactions/deposit")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .body(new CashDeskRequest(acctPubId, deposit, "Initial funding", "Funding"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(TransactionSummaryResponse.class);

        return new CustomerSetup(user.getId(), user.getPublicId(), token, acctPubId);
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
