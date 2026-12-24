package com.meridian.bank.statement;

import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import com.meridian.bank.account.dto.AccountResponse;
import com.meridian.bank.account.dto.KycDecisionRequest;
import com.meridian.bank.account.dto.KycDocumentResponse;
import com.meridian.bank.account.entity.KycReviewStatus;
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
import com.meridian.bank.statement.dto.StatementSummaryResponse;
import com.meridian.bank.transaction.dto.CashDeskRequest;
import com.meridian.bank.transaction.dto.TransactionDetailResponse;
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
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@ActiveProfiles("test")
@Import(StatementAndTransactionSearchIntegrationTest.OtpConfig.class)
class StatementAndTransactionSearchIntegrationTest {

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

    @BeforeEach
    void setupClient() {
        restTestClient = RestTestClient.bindToServer()
                .baseUrl("http://localhost:" + port)
                .build();
        rateLimitFilter.clearBuckets();
    }

    @Test
    void searchFilterDetailsOwnershipAndPdfStatementAndReceiptWork() throws Exception {
        String empEmail = "emp-stmt-" + System.nanoTime() + "@example.com";
        seedEmployee(empEmail);
        String employeeToken = login(empEmail, "Staff!2026Strong");

        String custAEmail = "stmt-a-" + System.nanoTime() + "@example.com";
        CustomerSetup custA = createVerifiedCustomer(custAEmail, "Rohan", "Verma", employeeToken);

        String custBEmail = "stmt-b-" + System.nanoTime() + "@example.com";
        CustomerSetup custB = createVerifiedCustomer(custBEmail, "Meera", "Iyer", employeeToken);

        TransactionSummaryResponse dep = restTestClient.post()
                .uri("/api/v1/transactions/deposit")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .body(new CashDeskRequest(custA.accountPublicId, "15000.00", "Initial deposit salary", "Salary"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(TransactionSummaryResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(dep).isNotNull();

        TransactionSummaryResponse wd = restTestClient.post()
                .uri("/api/v1/transactions/withdraw")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .body(new CashDeskRequest(custA.accountPublicId, "2500.00", "ATM weekend cash", "Cash"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(TransactionSummaryResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(wd).isNotNull();

        // Filter search by type & query text returns matching row only.
        Map<String, Object> searchResult = restTestClient.get()
                .uri("/api/v1/transactions?query=" + wd.reference() + "&type=WITHDRAWAL&minAmount=2000&maxAmount=3000")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<Map<String, Object>>() {})
                .returnResult()
                .getResponseBody();
        assertThat(searchResult).isNotNull();
        assertThat(searchResult.get("totalElements")).isEqualTo(1);

        // Customer A inspects detail; Customer B gets 404 on A's reference.
        TransactionDetailResponse detail = restTestClient.get()
                .uri("/api/v1/transactions/" + wd.reference())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .exchange()
                .expectStatus().isOk()
                .expectBody(TransactionDetailResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(detail).isNotNull();
        assertThat(detail.balanceAfter()).isEqualTo("12500.00");
        assertThat(detail.ledgerEntries()).hasSize(2);

        restTestClient.get()
                .uri("/api/v1/transactions/" + wd.reference())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custB.token)
                .exchange()
                .expectStatus().isNotFound();

        // Download receipt PDF & verify text content.
        byte[] receiptBytes = restTestClient.get()
                .uri("/api/v1/transactions/" + wd.reference() + "/receipt")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentType(MediaType.APPLICATION_PDF)
                .expectBody(byte[].class)
                .returnResult()
                .getResponseBody();
        assertThat(receiptBytes).isNotNull();
        try (PdfReader reader = new PdfReader(receiptBytes)) {
            String text = new PdfTextExtractor(reader).getTextFromPage(1);
            assertThat(text).contains(wd.reference());
            assertThat(text).contains("INR 2,500.00");
        }

        // Preview statement summary & download statement PDF.
        String todayIst = LocalDate.now(ZoneId.of("Asia/Kolkata")).toString();
        StatementSummaryResponse summary = restTestClient.get()
                .uri("/api/v1/statements/summary?accountPublicId=" + custA.accountPublicId
                        + "&fromDate=" + todayIst + "&toDate=" + todayIst)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .exchange()
                .expectStatus().isOk()
                .expectBody(StatementSummaryResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(summary).isNotNull();
        assertThat(summary.openingBalance()).isEqualTo("0.00");
        assertThat(summary.totalCredits()).isEqualTo("15000.00");
        assertThat(summary.totalDebits()).isEqualTo("2500.00");
        assertThat(summary.closingBalance()).isEqualTo("12500.00");
        assertThat(summary.lines()).hasSize(2);

        byte[] statementBytes = restTestClient.get()
                .uri("/api/v1/statements/download?accountPublicId=" + custA.accountPublicId
                        + "&fromDate=" + todayIst + "&toDate=" + todayIst)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentType(MediaType.APPLICATION_PDF)
                .expectBody(byte[].class)
                .returnResult()
                .getResponseBody();
        assertThat(statementBytes).isNotNull();
        try (PdfReader reader = new PdfReader(statementBytes)) {
            String text = new PdfTextExtractor(reader).getTextFromPage(1);
            assertThat(text).contains("Account Statement");
            assertThat(text).contains("INR 12,500.00");
            assertThat(text).contains(dep.reference());
        }
    }

    private record CustomerSetup(String token, String accountPublicId) {
    }

    private CustomerSetup createVerifiedCustomer(String email, String first, String last, String empToken) {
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

        return new CustomerSetup(token, accounts.get(0).publicId());
    }

    private void seedEmployee(String email) {
        if (userRepository.existsByEmailIgnoreCase(email)) {
            return;
        }
        Role empRole = roleRepository.findByName(RoleName.EMPLOYEE).orElseThrow();
        User emp = new User(email, passwordEncoder.encode("Staff!2026Strong"));
        emp.setStatus(UserStatus.ACTIVE);
        emp.addRole(empRole);
        userRepository.saveAndFlush(emp);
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
