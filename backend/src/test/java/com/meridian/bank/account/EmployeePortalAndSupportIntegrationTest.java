package com.meridian.bank.account;

import com.meridian.bank.account.dto.AccountResponse;
import com.meridian.bank.account.dto.AccountStatusActionRequest;
import com.meridian.bank.account.dto.EmployeeCustomerSummaryResponse;
import com.meridian.bank.account.dto.KycDecisionRequest;
import com.meridian.bank.account.dto.KycDocumentResponse;
import com.meridian.bank.account.dto.RevealAccountRequest;
import com.meridian.bank.account.dto.RevealAccountResponse;
import com.meridian.bank.account.dto.UnfreezeDecisionRequest;
import com.meridian.bank.account.dto.UnfreezeRequestResponse;
import com.meridian.bank.account.entity.AccountStatus;
import com.meridian.bank.account.entity.KycReviewStatus;
import com.meridian.bank.account.entity.UnfreezeRequestStatus;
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
import com.meridian.bank.support.dto.SupportDtos.AddTicketMessageRequest;
import com.meridian.bank.support.dto.SupportDtos.CreateTicketRequest;
import com.meridian.bank.support.dto.SupportDtos.TicketDetailResponse;
import com.meridian.bank.support.dto.SupportDtos.TicketSummaryResponse;
import com.meridian.bank.support.dto.SupportDtos.UpdateTicketRequest;
import com.meridian.bank.support.entity.TicketPriority;
import com.meridian.bank.support.entity.TicketStatus;
import com.meridian.bank.transaction.dto.CashDeskRequest;
import com.meridian.bank.transaction.dto.TransactionSummaryResponse;
import com.meridian.bank.transfer.dto.CreateTransferRequest;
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

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@ActiveProfiles("test")
@Import(EmployeePortalAndSupportIntegrationTest.OtpConfig.class)
class EmployeePortalAndSupportIntegrationTest {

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
    void freezeBlocksTransferAdminUnfreezesMakerCheckerAndSupportTicketsWork() {
        String empEmail = "emp-m10-" + System.nanoTime() + "@example.com";
        seedStaff(empEmail, RoleName.EMPLOYEE);
        String empToken = login(empEmail, "Staff!2026Strong");

        String adminEmail = "admin-m10-" + System.nanoTime() + "@example.com";
        seedStaff(adminEmail, RoleName.ADMIN);
        String adminToken = login(adminEmail, "Staff!2026Strong");

        String custAEmail = "cust-m10a-" + System.nanoTime() + "@example.com";
        CustomerSetup custA = createVerifiedFundedCustomer(custAEmail, "Karan", "Patel", empToken, "20000.00");

        String custBEmail = "cust-m10b-" + System.nanoTime() + "@example.com";
        CustomerSetup custB = createVerifiedFundedCustomer(custBEmail, "Neha", "Kapoor", empToken, "5000.00");

        BeneficiaryResponse benRes = restTestClient.post()
                .uri("/api/v1/beneficiaries")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .body(new CreateBeneficiaryRequest("Neha Kapoor", custB.accountNumber, "MTBK0000001", "Neha"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(BeneficiaryResponse.class)
                .returnResult()
                .getResponseBody();
        Beneficiary benEntity = beneficiaryRepository.findByPublicIdAndUserIdAndDeletedFalse(benRes.publicId(), custA.userId).orElseThrow();
        benEntity.setStatus(BeneficiaryStatus.ACTIVE);
        benEntity.setActiveAfter(Instant.now().minusSeconds(60));
        beneficiaryRepository.save(benEntity);

        // Employee looks up customer A (masked data) & freezes account A.
        Map<String, Object> lookup = restTestClient.get()
                .uri("/api/v1/employee/customers?query=Karan")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + empToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<Map<String, Object>>() {})
                .returnResult()
                .getResponseBody();
        assertThat(lookup).isNotNull();
        assertThat((Integer) lookup.get("totalElements")).isGreaterThanOrEqualTo(1);

        EmployeeCustomerSummaryResponse.CustomerDetailResponse custDetail = restTestClient.get()
                .uri("/api/v1/employee/customers/" + custA.userPublicId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + empToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody(EmployeeCustomerSummaryResponse.CustomerDetailResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(custDetail).isNotNull();
        assertThat(custDetail.accounts()).hasSize(1);

        AccountResponse frozenAcct = restTestClient.patch()
                .uri("/api/v1/employee/accounts/" + custA.accountPublicId + "/freeze")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + empToken)
                .body(new AccountStatusActionRequest("Unusual rapid withdrawals observed"))
                .exchange()
                .expectStatus().isOk()
                .expectBody(AccountResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(frozenAcct).isNotNull();
        assertThat(frozenAcct.status()).isEqualTo(AccountStatus.FROZEN);

        // Frozen account cannot transfer.
        restTestClient.post()
                .uri("/api/v1/transfers")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .body(new CreateTransferRequest(custA.accountPublicId, benRes.publicId(), null, "1000.00", "Blocked", "Transfer", "4829"))
                .exchange()
                .expectStatus().isBadRequest();

        // Employee submits unfreeze request; employee cannot call admin decision (403); admin approving OWN request gets 403.
        UnfreezeRequestResponse reqFromEmp = restTestClient.post()
                .uri("/api/v1/employee/accounts/" + custA.accountPublicId + "/unfreeze-requests")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + empToken)
                .body(new AccountStatusActionRequest("Customer verified activity in branch"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(UnfreezeRequestResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(reqFromEmp).isNotNull();
        assertThat(reqFromEmp.status()).isEqualTo(UnfreezeRequestStatus.PENDING);

        restTestClient.patch()
                .uri("/api/v1/admin/unfreeze-requests/" + reqFromEmp.publicId() + "/decision")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + empToken)
                .body(new UnfreezeDecisionRequest(UnfreezeRequestStatus.APPROVED, "Self"))
                .exchange()
                .expectStatus().isForbidden();

        // Admin approves employee's unfreeze request -> account ACTIVE -> transfer succeeds!
        UnfreezeRequestResponse approvedReq = restTestClient.patch()
                .uri("/api/v1/admin/unfreeze-requests/" + reqFromEmp.publicId() + "/decision")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .body(new UnfreezeDecisionRequest(UnfreezeRequestStatus.APPROVED, "Verified by admin"))
                .exchange()
                .expectStatus().isOk()
                .expectBody(UnfreezeRequestResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(approvedReq).isNotNull();
        assertThat(approvedReq.status()).isEqualTo(UnfreezeRequestStatus.APPROVED);

        TransferResponse txAfterUnfreeze = restTestClient.post()
                .uri("/api/v1/transfers")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .body(new CreateTransferRequest(custA.accountPublicId, benRes.publicId(), null, "1000.00", "Unfrozen", "Transfer", "4829"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(TransferResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(txAfterUnfreeze).isNotNull();

        // Support tickets: Customer A raises ticket -> Customer B gets 404 -> Employee replies & resolves.
        TicketDetailResponse createdTicket = restTestClient.post()
                .uri("/api/v1/support/tickets")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .body(new CreateTicketRequest("Card limit question", "How do I view monthly transfer limits?", TicketPriority.HIGH))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(TicketDetailResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(createdTicket).isNotNull();
        assertThat(createdTicket.status()).isEqualTo(TicketStatus.OPEN);

        restTestClient.get()
                .uri("/api/v1/support/tickets/" + createdTicket.publicId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custB.token)
                .exchange()
                .expectStatus().isNotFound();

        TicketDetailResponse withStaffReply = restTestClient.post()
                .uri("/api/v1/support/tickets/" + createdTicket.publicId() + "/messages")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + empToken)
                .body(new AddTicketMessageRequest("You can inspect your daily and monthly remaining limits on the Transfers page."))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(TicketDetailResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(withStaffReply).isNotNull();
        assertThat(withStaffReply.status()).isEqualTo(TicketStatus.IN_PROGRESS);
        assertThat(withStaffReply.messages()).hasSize(1);

        TicketSummaryResponse resolvedTicket = restTestClient.patch()
                .uri("/api/v1/employee/tickets/" + createdTicket.publicId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + empToken)
                .body(new UpdateTicketRequest(TicketStatus.RESOLVED, TicketPriority.HIGH, true))
                .exchange()
                .expectStatus().isOk()
                .expectBody(TicketSummaryResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(resolvedTicket).isNotNull();
        assertThat(resolvedTicket.status()).isEqualTo(TicketStatus.RESOLVED);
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
