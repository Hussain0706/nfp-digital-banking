package com.meridian.bank.beneficiary;

import com.meridian.bank.account.dto.AccountResponse;
import com.meridian.bank.account.dto.KycDecisionRequest;
import com.meridian.bank.account.dto.KycDocumentResponse;
import com.meridian.bank.account.dto.RevealAccountRequest;
import com.meridian.bank.account.dto.RevealAccountResponse;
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
import com.meridian.bank.beneficiary.dto.BeneficiaryResponse;
import com.meridian.bank.beneficiary.dto.CreateBeneficiaryRequest;
import com.meridian.bank.beneficiary.entity.Beneficiary;
import com.meridian.bank.beneficiary.entity.BeneficiaryStatus;
import com.meridian.bank.beneficiary.repository.BeneficiaryRepository;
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
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@ActiveProfiles("test")
@Import(BeneficiaryIntegrationTest.OtpConfig.class)
class BeneficiaryIntegrationTest {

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
    private BeneficiaryRepository beneficiaryRepository;

    @TestConfiguration
    static class OtpConfig {
        @Bean
        OtpCapture beneficiaryOtpCapture() {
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

    // Proves beneficiary starts PENDING during cooling period, transitions to ACTIVE once cooling ends, and enforces soft delete + isolation.
    @Test
    void beneficiaryCoolingPeriodAndSoftDeleteFlow() {
        String empToken = ensureEmployeeAndLogin("emp.bene@meridianbank.example.com", "Employee!2026Bene");
        CustomerSetup sender = createActiveCustomer("sender.bene@example.com", "Meridian!2026Send", "4829", empToken);
        CustomerSetup recipient = createActiveCustomer("recv.bene@example.com", "Meridian!2026Recv", "7391", empToken);

        // Cannot add own account as beneficiary.
        restTestClient.post()
                .uri("/api/v1/beneficiaries")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sender.token())
                .body(new CreateBeneficiaryRequest("Self", sender.accountNumber(), "MTBK0000001", "Me"))
                .exchange()
                .expectStatus().isBadRequest();

        // Add recipient -> starts PENDING.
        BeneficiaryResponse created = restTestClient.post()
                .uri("/api/v1/beneficiaries")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sender.token())
                .body(new CreateBeneficiaryRequest("Priya Nair", recipient.accountNumber(), "MTBK0000001", "Priya"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(BeneficiaryResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(created).isNotNull();
        assertThat(created.status()).isEqualTo(BeneficiaryStatus.PENDING);
        assertThat(created.remainingCoolingSeconds()).isGreaterThan(0);
        assertThat(created.accountNumberMasked()).startsWith("•••• ");

        // Duplicate add returns 409 Conflict.
        restTestClient.post()
                .uri("/api/v1/beneficiaries")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sender.token())
                .body(new CreateBeneficiaryRequest("Priya Nair", recipient.accountNumber(), "MTBK0000001", "Priya"))
                .exchange()
                .expectStatus().isEqualTo(409);

        // Simulate cooling period elapsed.
        Beneficiary entity = beneficiaryRepository.findAll().stream()
                .filter(b -> b.getPublicId().equals(created.publicId()))
                .findFirst()
                .orElseThrow();
        entity.setActiveAfter(Instant.now().minusSeconds(5));
        beneficiaryRepository.saveAndFlush(entity);

        List<BeneficiaryResponse> listAfterCooling = restTestClient.get()
                .uri("/api/v1/beneficiaries")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sender.token())
                .exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<List<BeneficiaryResponse>>() {})
                .returnResult()
                .getResponseBody();
        assertThat(listAfterCooling).isNotNull().hasSize(1);
        assertThat(listAfterCooling.get(0).status()).isEqualTo(BeneficiaryStatus.ACTIVE);
        assertThat(listAfterCooling.get(0).remainingCoolingSeconds()).isZero();

        // Another customer cannot delete sender's beneficiary (404).
        restTestClient.delete()
                .uri("/api/v1/beneficiaries/" + created.publicId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + recipient.token())
                .exchange()
                .expectStatus().isNotFound();

        // Sender soft-deletes beneficiary -> 204 No Content and disappears from list.
        restTestClient.delete()
                .uri("/api/v1/beneficiaries/" + created.publicId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sender.token())
                .exchange()
                .expectStatus().isNoContent();

        List<BeneficiaryResponse> afterDelete = restTestClient.get()
                .uri("/api/v1/beneficiaries")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sender.token())
                .exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<List<BeneficiaryResponse>>() {})
                .returnResult()
                .getResponseBody();
        assertThat(afterDelete).isEmpty();
    }

    private record CustomerSetup(String token, String accountNumber) {
    }

    private CustomerSetup createActiveCustomer(String email, String password, String pin, String empToken) {
        restTestClient.post()
                .uri("/api/v1/auth/register")
                .body(new RegisterRequest("Aarav", "Test", email, "+919876543210", password))
                .exchange()
                .expectStatus().isCreated();
        restTestClient.post()
                .uri("/api/v1/auth/verify-otp")
                .body(new VerifyOtpRequest(email, otpCapture.get(email)))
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

        byte[] png = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("documentType", "IDENTITY_CARD");
        body.add("documentNumberMasked", "DOC-XXXX-1234");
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
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + login.accessToken())
                .body(body)
                .exchange()
                .expectStatus().isCreated()
                .expectBody(KycDocumentResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(doc).isNotNull();

        restTestClient.patch()
                .uri("/api/v1/employee/kyc/" + doc.publicId() + "/decision")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + empToken)
                .body(new KycDecisionRequest(KycReviewStatus.APPROVED, "Verified"))
                .exchange()
                .expectStatus().isOk();

        List<AccountResponse> accounts = restTestClient.get()
                .uri("/api/v1/accounts")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + login.accessToken())
                .exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<List<AccountResponse>>() {})
                .returnResult()
                .getResponseBody();
        assertThat(accounts).isNotNull().hasSize(1);

        RevealAccountResponse revealed = restTestClient.post()
                .uri("/api/v1/accounts/" + accounts.get(0).publicId() + "/reveal")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + login.accessToken())
                .body(new RevealAccountRequest(pin))
                .exchange()
                .expectStatus().isOk()
                .expectBody(RevealAccountResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(revealed).isNotNull();

        return new CustomerSetup(login.accessToken(), revealed.accountNumber());
    }

    private String ensureEmployeeAndLogin(String email, String password) {
        if (!userRepository.existsByEmailIgnoreCase(email)) {
            Role empRole = roleRepository.findByName(RoleName.EMPLOYEE).orElseThrow();
            User emp = new User(email, passwordEncoder.encode(password));
            emp.setStatus(UserStatus.ACTIVE);
            emp.addRole(empRole);
            userRepository.saveAndFlush(emp);
        }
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
