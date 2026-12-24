package com.meridian.bank.account;

import com.meridian.bank.account.dto.AccountResponse;
import com.meridian.bank.account.dto.KycDecisionRequest;
import com.meridian.bank.account.dto.KycDocumentResponse;
import com.meridian.bank.account.dto.RevealAccountRequest;
import com.meridian.bank.account.dto.RevealAccountResponse;
import com.meridian.bank.account.entity.AccountStatus;
import com.meridian.bank.account.entity.KycReviewStatus;
import com.meridian.bank.admin.repository.AuditLogRepository;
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
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@ActiveProfiles("test")
@Import(KycAndAccountIntegrationTest.OtpCaptureConfig.class)
class KycAndAccountIntegrationTest {

    @Container
    @ServiceConnection
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.4");

    @TempDir
    static Path tempUploadDir;

    @DynamicPropertySource
    static void overrideUploadDir(DynamicPropertyRegistry registry) {
        registry.add("app.storage.kyc-dir", () -> tempUploadDir.toString());
    }

    @MockitoBean
    private JavaMailSender javaMailSender;

    @LocalServerPort
    private int port;

    private RestTestClient restTestClient;

    @Autowired
    private OtpCaptureListener otpCapture;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private RateLimitFilter rateLimitFilter;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @TestConfiguration
    static class OtpCaptureConfig {
        @Bean
        OtpCaptureListener kycOtpCaptureListener() {
            return new OtpCaptureListener();
        }
    }

    static class OtpCaptureListener {
        private final Map<String, String> codes = new ConcurrentHashMap<>();

        @EventListener
        public void handle(OtpEmailRequestedEvent event) {
            codes.put(event.recipientEmail().toLowerCase(), event.otpCode());
        }

        String getCode(String email) {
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

    // Proves end-to-end KYC upload, spoofed file rejection, employee approval activating account, cross-customer 404 isolation, and PIN-gated unmasking.
    @Test
    void kycApprovalActivatesAccountAndEnforcesIsolationAndPinReveal() {
        String customerAToken = registerLoginAndSetPin("customer.a@example.com", "Meridian!2026CustA", "4829");
        String customerBToken = registerLoginAndSetPin("customer.b@example.com", "Meridian!2026CustB", "7391");
        String employeeToken = createEmployeeAndLogin("emp.kyc@meridianbank.example.com", "Employee!2026Kyc");

        // Spoofed executable disguised as JPEG must be rejected by magic-byte check.
        MultiValueMap<String, Object> badUpload = buildMultipart("IDENTITY_CARD", "DOC-XXXX-0001", "evil.jpg",
                MediaType.IMAGE_JPEG, new byte[]{0x4D, 0x5A, 0x00, 0x01});
        restTestClient.post()
                .uri("/api/v1/kyc/documents")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                .body(badUpload)
                .exchange()
                .expectStatus().isBadRequest();

        // Valid PNG upload succeeds.
        byte[] validPng = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        MultiValueMap<String, Object> validUpload = buildMultipart("IDENTITY_CARD", "DOC-XXXX-4821", "id-card.png",
                MediaType.IMAGE_PNG, validPng);

        KycDocumentResponse uploaded = restTestClient.post()
                .uri("/api/v1/kyc/documents")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                .body(validUpload)
                .exchange()
                .expectStatus().isCreated()
                .expectBody(KycDocumentResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(uploaded).isNotNull();
        assertThat(uploaded.status()).isEqualTo(KycReviewStatus.PENDING);

        // Customer requests savings account -> starts in PENDING_KYC with masked number.
        AccountResponse pendingAccount = restTestClient.post()
                .uri("/api/v1/accounts")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                .exchange()
                .expectStatus().isCreated()
                .expectBody(AccountResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(pendingAccount).isNotNull();
        assertThat(pendingAccount.status()).isEqualTo(AccountStatus.PENDING_KYC);
        assertThat(pendingAccount.accountNumberMasked()).startsWith("•••• ");

        // Customer cannot access employee KYC queue.
        restTestClient.get()
                .uri("/api/v1/employee/kyc/pending")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                .exchange()
                .expectStatus().isForbidden();

        // Employee streams document file and approves KYC.
        restTestClient.get()
                .uri("/api/v1/employee/kyc/" + uploaded.publicId() + "/file")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken)
                .exchange()
                .expectStatus().isOk();

        KycDocumentResponse approvedDoc = restTestClient.patch()
                .uri("/api/v1/employee/kyc/" + uploaded.publicId() + "/decision")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken)
                .body(new KycDecisionRequest(KycReviewStatus.APPROVED, "Verified placeholder ID document"))
                .exchange()
                .expectStatus().isOk()
                .expectBody(KycDocumentResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(approvedDoc).isNotNull();
        assertThat(approvedDoc.status()).isEqualTo(KycReviewStatus.APPROVED);

        // Customer A now sees ACTIVE account with status history.
        List<AccountResponse> accounts = restTestClient.get()
                .uri("/api/v1/accounts")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<List<AccountResponse>>() {})
                .returnResult()
                .getResponseBody();
        assertThat(accounts).isNotNull().hasSize(1);
        assertThat(accounts.get(0).status()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(accounts.get(0).statusHistory()).hasSize(2);

        // Customer B requesting Customer A's account must receive 404, not 403.
        restTestClient.get()
                .uri("/api/v1/accounts/" + pendingAccount.publicId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerBToken)
                .exchange()
                .expectStatus().isNotFound();

        // Customer A reveals full 12-digit account number using PIN.
        RevealAccountResponse revealed = restTestClient.post()
                .uri("/api/v1/accounts/" + pendingAccount.publicId() + "/reveal")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                .body(new RevealAccountRequest("4829"))
                .exchange()
                .expectStatus().isOk()
                .expectBody(RevealAccountResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(revealed).isNotNull();
        assertThat(revealed.accountNumber()).hasSize(12).startsWith("0001");

        // 3 wrong PIN attempts lock the transaction PIN (423 Locked).
        for (int i = 0; i < 2; i++) {
            restTestClient.post()
                    .uri("/api/v1/accounts/" + pendingAccount.publicId() + "/reveal")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                    .body(new RevealAccountRequest("9999"))
                    .exchange()
                    .expectStatus().isBadRequest();
        }
        restTestClient.post()
                .uri("/api/v1/accounts/" + pendingAccount.publicId() + "/reveal")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerAToken)
                .body(new RevealAccountRequest("9999"))
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.LOCKED);

        assertThat(auditLogRepository.count()).isGreaterThan(0);
    }

    private MultiValueMap<String, Object> buildMultipart(
            String docType,
            String docNumberMasked,
            String filename,
            MediaType contentType,
            byte[] bytes) {
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("documentType", docType);
        body.add("documentNumberMasked", docNumberMasked);
        ByteArrayResource resource = new ByteArrayResource(bytes) {
            @Override
            public String getFilename() {
                return filename;
            }
        };
        HttpHeaders fileHeaders = new HttpHeaders();
        fileHeaders.setContentType(contentType);
        body.add("file", new org.springframework.http.HttpEntity<>(resource, fileHeaders));
        return body;
    }

    private String registerLoginAndSetPin(String email, String password, String pin) {
        restTestClient.post()
                .uri("/api/v1/auth/register")
                .body(new RegisterRequest("Test", "Customer", email, "+919876543210", password))
                .exchange()
                .expectStatus().isCreated();
        restTestClient.post()
                .uri("/api/v1/auth/verify-otp")
                .body(new VerifyOtpRequest(email, otpCapture.getCode(email)))
                .exchange()
                .expectStatus().isOk();
        AuthTokenResponse login = restTestClient.post()
                .uri("/api/v1/auth/login")
                .body(new LoginRequest(email, password))
                .exchange()
                .expectStatus().isOk()
                .expectBody(AuthTokenResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(login).isNotNull();
        restTestClient.post()
                .uri("/api/v1/security/pin")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + login.accessToken())
                .body(new SetTransactionPinRequest(pin, null))
                .exchange()
                .expectStatus().isOk();
        return login.accessToken();
    }

    private String createEmployeeAndLogin(String email, String password) {
        Role employeeRole = roleRepository.findByName(RoleName.EMPLOYEE).orElseThrow();
        User employee = new User(email, passwordEncoder.encode(password));
        employee.setStatus(UserStatus.ACTIVE);
        employee.addRole(employeeRole);
        userRepository.saveAndFlush(employee);

        AuthTokenResponse login = restTestClient.post()
                .uri("/api/v1/auth/login")
                .body(new LoginRequest(email, password))
                .exchange()
                .expectStatus().isOk()
                .expectBody(AuthTokenResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(login).isNotNull();
        return login.accessToken();
    }
}
