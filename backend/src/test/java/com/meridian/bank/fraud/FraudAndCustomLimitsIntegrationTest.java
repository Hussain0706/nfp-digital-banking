package com.meridian.bank.fraud;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.meridian.bank.account.dto.AccountResponse;
import com.meridian.bank.account.dto.KycDecisionRequest;
import com.meridian.bank.account.dto.KycDocumentResponse;
import com.meridian.bank.account.dto.RevealAccountRequest;
import com.meridian.bank.account.dto.RevealAccountResponse;
import com.meridian.bank.account.entity.KycReviewStatus;
import com.meridian.bank.admin.dto.AdminDtos.CustomerLimitsResponse;
import com.meridian.bank.admin.dto.AdminDtos.FraudAlertItem;
import com.meridian.bank.admin.dto.AdminDtos.SettingUpdateItem;
import com.meridian.bank.admin.dto.AdminDtos.UpdateCustomerLimitsRequest;
import com.meridian.bank.admin.dto.AdminDtos.UpdateSystemSettingsRequest;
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
import com.meridian.bank.transaction.dto.CashDeskRequest;
import com.meridian.bank.transaction.dto.TransactionSummaryResponse;
import com.meridian.bank.transfer.dto.CreateTransferRequest;
import com.meridian.bank.transfer.dto.TransferLimitsResponse;
import com.meridian.bank.transfer.dto.TransferResponse;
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
@Import(FraudAndCustomLimitsIntegrationTest.OtpConfig.class)
class FraudAndCustomLimitsIntegrationTest {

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
    void fraudRulesFlagWithoutBlockingUnlessHoldEnabledAndCustomLimitsEnforceOverrides() {
        String empEmail = "emp-m12b-" + System.nanoTime() + "@example.com";
        seedStaff(empEmail, RoleName.EMPLOYEE);
        String empToken = login(empEmail, "Staff!2026Strong");

        String adminEmail = "admin-m12b-" + System.nanoTime() + "@example.com";
        seedStaff(adminEmail, RoleName.ADMIN);
        String adminToken = login(adminEmail, "Staff!2026Strong");

        String custAEmail = "cust-m12b-a-" + System.nanoTime() + "@example.com";
        CustomerSetup custA = createVerifiedFundedCustomer(custAEmail, "Vikram", "Desai", empToken, "80000.00");

        String custBEmail = "cust-m12b-b-" + System.nanoTime() + "@example.com";
        CustomerSetup custB = createVerifiedFundedCustomer(custBEmail, "Sonia", "Rao", empToken, "5000.00");

        BeneficiaryResponse ben = restTestClient.post()
                .uri("/api/v1/beneficiaries")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .body(new CreateBeneficiaryRequest("Sonia Rao", custB.accountNumber, "MTBK0000001", "Sonia"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(BeneficiaryResponse.class)
                .returnResult()
                .getResponseBody();
        Beneficiary benEntity = beneficiaryRepository.findByPublicIdAndUserIdAndDeletedFalse(ben.publicId(), custA.userId).orElseThrow();
        benEntity.setStatus(BeneficiaryStatus.ACTIVE);
        benEntity.setActiveAfter(Instant.now().minusSeconds(60));
        beneficiaryRepository.save(benEntity);

        // Rule 1b: > ₹50,000 transfer to newly added beneficiary succeeds (FRAUD_HOLD_ENABLED=false) and logs OPEN alert.
        restTestClient.post()
                .uri("/api/v1/transfers")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .body(new CreateTransferRequest(custA.accountPublicId, ben.publicId(), null, "55000.00", "Large transfer", "Transfer", "4829"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(TransferResponse.class);

        PageSlice<FraudAlertItem> alertsAfterHighValue = fetchOpenAlerts(adminToken);
        assertThat(alertsAfterHighValue.content())
                .anyMatch(a -> a.ruleTriggered().contains("Simulated risk indicator")
                        && a.ruleTriggered().contains("NEW_BENEFICIARY_GT_50K"));

        // Rule 2 & Rule 4: Change PIN -> 2 more transfers -> 3rd repeat within 10 mins triggers REPEAT_BENEFICIARY_10M + RECENT_PIN_OR_PW_CHANGE.
        restTestClient.post()
                .uri("/api/v1/security/pin")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .body(new SetTransactionPinRequest("5937", "4829"))
                .exchange()
                .expectStatus().isOk();

        for (int i = 0; i < 2; i++) {
            restTestClient.post()
                    .uri("/api/v1/transfers")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                    .header("Idempotency-Key", UUID.randomUUID().toString())
                    .body(new CreateTransferRequest(custA.accountPublicId, ben.publicId(), null, "500.00", "Repeat " + i, "Transfer", "5937"))
                    .exchange()
                    .expectStatus().isCreated();
        }

        PageSlice<FraudAlertItem> alertsAfterRepeat = fetchOpenAlerts(adminToken);
        assertThat(alertsAfterRepeat.content())
                .anyMatch(a -> a.ruleTriggered().contains("RECENT_PIN_OR_PW_CHANGE")
                        && a.ruleTriggered().contains("REPEAT_BENEFICIARY_10M"));

        // Enable FRAUD_HOLD_ENABLED = true -> next risky transfer returns 422 FRAUD_HOLD_TRIGGERED and does NOT debit.
        restTestClient.put()
                .uri("/api/v1/admin/settings")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .body(new UpdateSystemSettingsRequest(
                        List.of(new SettingUpdateItem("FRAUD_HOLD_ENABLED", "true")),
                        "Testing fraud hold enforcement"
                ))
                .exchange()
                .expectStatus().isOk();

        String balanceBeforeHold = fetchPrimaryBalance(custA.token);
        restTestClient.post()
                .uri("/api/v1/transfers")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .body(new CreateTransferRequest(custA.accountPublicId, ben.publicId(), null, "400.00", "Should hold", "Transfer", "5937"))
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);

        assertThat(fetchPrimaryBalance(custA.token)).isEqualTo(balanceBeforeHold);

        restTestClient.put()
                .uri("/api/v1/admin/settings")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .body(new UpdateSystemSettingsRequest(
                        List.of(new SettingUpdateItem("FRAUD_HOLD_ENABLED", "false")),
                        "Restore non-blocking default"
                ))
                .exchange()
                .expectStatus().isOk();

        // Admin sets per-customer limits override on custA (per-transfer: 2000.00, daily: 5000.00, monthly: 10000.00).
        CustomerLimitsResponse updatedLimits = restTestClient.put()
                .uri("/api/v1/admin/users/" + custA.userPublicId + "/limits")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .body(new UpdateCustomerLimitsRequest("2000.00", "5000.00", "10000.00", "Risk review tightening"))
                .exchange()
                .expectStatus().isOk()
                .expectBody(CustomerLimitsResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(updatedLimits).isNotNull();
        assertThat(updatedLimits.customOverride()).isTrue();
        assertThat(updatedLimits.perTransferLimit()).isEqualTo("2000.00");

        TransferLimitsResponse customerSeesLimits = restTestClient.get()
                .uri("/api/v1/transfers/limits")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .exchange()
                .expectStatus().isOk()
                .expectBody(TransferLimitsResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(customerSeesLimits.perTransferLimit()).isEqualTo("2000.00");

        // ₹2,500 transfer exceeds custom ₹2,000 per-transfer limit -> 400 Bad Request.
        restTestClient.post()
                .uri("/api/v1/transfers")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .body(new CreateTransferRequest(custA.accountPublicId, ben.publicId(), null, "2500.00", "Over custom limit", "Transfer", "5937"))
                .exchange()
                .expectStatus().isBadRequest();

        // Admin resets override -> reverts to bank default (100000.00).
        CustomerLimitsResponse resetLimits = restTestClient.delete()
                .uri("/api/v1/admin/users/" + custA.userPublicId + "/limits")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody(CustomerLimitsResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(resetLimits.customOverride()).isFalse();
        assertThat(resetLimits.perTransferLimit()).isEqualTo("100000.00");
    }

    private PageSlice<FraudAlertItem> fetchOpenAlerts(String adminToken) {
        return restTestClient.get()
                .uri("/api/v1/admin/fraud-alerts?status=OPEN&page=0&size=20")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<PageSlice<FraudAlertItem>>() {})
                .returnResult()
                .getResponseBody();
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

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record PageSlice<T>(List<T> content, long totalElements, int totalPages, int number, int size) {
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
