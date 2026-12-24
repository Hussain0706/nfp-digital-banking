package com.meridian.bank.transfer;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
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
import com.meridian.bank.notification.entity.Notification;
import com.meridian.bank.notification.repository.NotificationRepository;
import com.meridian.bank.transaction.dto.CashDeskRequest;
import com.meridian.bank.transaction.dto.TransactionSummaryResponse;
import com.meridian.bank.transfer.dto.ScheduledTransferDtos.CreateScheduledTransferRequest;
import com.meridian.bank.transfer.dto.ScheduledTransferDtos.ScheduledTransferResponse;
import com.meridian.bank.transfer.entity.ScheduledFrequency;
import com.meridian.bank.transfer.entity.ScheduledTransfer;
import com.meridian.bank.transfer.entity.ScheduledTransferStatus;
import com.meridian.bank.transfer.repository.ScheduledTransferRepository;
import com.meridian.bank.transfer.service.ScheduledTransferService;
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
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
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
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "app.scheduler.enabled=false"
)
@Testcontainers
@ActiveProfiles("test")
@Import(ScheduledTransferIntegrationTest.OtpConfig.class)
class ScheduledTransferIntegrationTest {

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
    private ScheduledTransferRepository scheduledTransferRepository;
    @Autowired
    private NotificationRepository notificationRepository;
    @Autowired
    private ScheduledTransferService scheduledTransferService;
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
    void scheduledTransferExecutesWithSkipLockedRetriesThreeTimesAndNotifiesOnFailure() {
        String empEmail = "emp-m12-" + System.nanoTime() + "@example.com";
        seedStaff(empEmail, RoleName.EMPLOYEE);
        String empToken = login(empEmail, "Staff!2026Strong");

        String custAEmail = "cust-m12a-" + System.nanoTime() + "@example.com";
        CustomerSetup custA = createVerifiedFundedCustomer(custAEmail, "Aarav", "Nair", empToken, "20000.00");

        String custBEmail = "cust-m12b-" + System.nanoTime() + "@example.com";
        CustomerSetup custB = createVerifiedFundedCustomer(custBEmail, "Meera", "Iyer", empToken, "5000.00");

        BeneficiaryResponse ben = restTestClient.post()
                .uri("/api/v1/beneficiaries")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .body(new CreateBeneficiaryRequest("Meera Iyer", custB.accountNumber, "MTBK0000001", "Meera"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(BeneficiaryResponse.class)
                .returnResult()
                .getResponseBody();
        Beneficiary benEntity = beneficiaryRepository.findByPublicIdAndUserIdAndDeletedFalse(ben.publicId(), custA.userId).orElseThrow();
        benEntity.setStatus(BeneficiaryStatus.ACTIVE);
        benEntity.setActiveAfter(Instant.now().minusSeconds(60));
        beneficiaryRepository.save(benEntity);

        // Wrong PIN is rejected when creating standing instruction.
        restTestClient.post()
                .uri("/api/v1/scheduled-transfers")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .body(new CreateScheduledTransferRequest(
                        custA.accountPublicId,
                        ben.publicId(),
                        "3500.00",
                        ScheduledFrequency.MONTHLY,
                        Instant.now().plus(1, ChronoUnit.DAYS),
                        null,
                        "Monthly SIP",
                        "Investments",
                        "9999"
                ))
                .exchange()
                .expectStatus().isBadRequest();

        // Create valid MONTHLY scheduled transfer.
        ScheduledTransferResponse monthly = restTestClient.post()
                .uri("/api/v1/scheduled-transfers")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .body(new CreateScheduledTransferRequest(
                        custA.accountPublicId,
                        ben.publicId(),
                        "3500.00",
                        ScheduledFrequency.MONTHLY,
                        Instant.now().plus(1, ChronoUnit.HOURS),
                        null,
                        "Monthly SIP",
                        "Investments",
                        "4829"
                ))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(ScheduledTransferResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(monthly).isNotNull();
        assertThat(monthly.status()).isEqualTo(ScheduledTransferStatus.ACTIVE);

        // Make it due in DB and invoke processor.
        makeDue(monthly.publicId(), Instant.now().minusSeconds(60));
        int executed = scheduledTransferService.processDueTransfers();
        assertThat(executed).isEqualTo(1);

        // Verify balances shifted cleanly through TransferService & ledger.
        List<AccountResponse> aAccounts = fetchAccounts(custA.token);
        List<AccountResponse> bAccounts = fetchAccounts(custB.token);
        assertThat(aAccounts.get(0).balance()).isEqualTo("16500.00");
        assertThat(bAccounts.get(0).balance()).isEqualTo("8500.00");

        ScheduledTransfer updatedMonthly = scheduledTransferRepository.findByPublicIdAndUserId(monthly.publicId(), custA.userId).orElseThrow();
        assertThat(updatedMonthly.getStatus()).isEqualTo(ScheduledTransferStatus.ACTIVE);
        assertThat(updatedMonthly.getLastTransactionReference()).startsWith("TXN-");
        assertThat(updatedMonthly.getNextRunAt()).isAfter(Instant.now().plus(20, ChronoUnit.DAYS));

        // Ownership enforcement: Customer B gets 404 on Customer A's instruction.
        restTestClient.patch()
                .uri("/api/v1/scheduled-transfers/" + monthly.publicId() + "/pause")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custB.token)
                .exchange()
                .expectStatus().isNotFound();

        // Pause -> Resume -> Cancel flow.
        ScheduledTransferResponse paused = restTestClient.patch()
                .uri("/api/v1/scheduled-transfers/" + monthly.publicId() + "/pause")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .exchange()
                .expectStatus().isOk()
                .expectBody(ScheduledTransferResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(paused.status()).isEqualTo(ScheduledTransferStatus.PAUSED);

        ScheduledTransferResponse resumed = restTestClient.patch()
                .uri("/api/v1/scheduled-transfers/" + monthly.publicId() + "/resume")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .exchange()
                .expectStatus().isOk()
                .expectBody(ScheduledTransferResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(resumed.status()).isEqualTo(ScheduledTransferStatus.ACTIVE);

        ScheduledTransferResponse cancelled = restTestClient.delete()
                .uri("/api/v1/scheduled-transfers/" + monthly.publicId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .exchange()
                .expectStatus().isOk()
                .expectBody(ScheduledTransferResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(cancelled.status()).isEqualTo(ScheduledTransferStatus.CANCELLED);

        // Insufficient-funds scheduled transfer retries 3 times, then becomes FAILED & notifies customer.
        ScheduledTransferResponse failingOneTime = restTestClient.post()
                .uri("/api/v1/scheduled-transfers")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .body(new CreateScheduledTransferRequest(
                        custA.accountPublicId,
                        ben.publicId(),
                        "50000.00",
                        ScheduledFrequency.ONE_TIME,
                        Instant.now().plus(1, ChronoUnit.HOURS),
                        null,
                        "Oversized rent",
                        "Housing",
                        "4829"
                ))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(ScheduledTransferResponse.class)
                .returnResult()
                .getResponseBody();

        for (int attempt = 1; attempt <= 3; attempt++) {
            makeDue(failingOneTime.publicId(), Instant.now().minusSeconds(60));
            scheduledTransferService.processDueTransfers();
        }

        ScheduledTransfer failedEntity = scheduledTransferRepository
                .findByPublicIdAndUserId(failingOneTime.publicId(), custA.userId)
                .orElseThrow();
        assertThat(failedEntity.getStatus()).isEqualTo(ScheduledTransferStatus.FAILED);
        assertThat(failedEntity.getRetryCount()).isEqualTo(3);

        List<Notification> notifications = notificationRepository
                .findByUserIdOrderByCreatedAtDesc(custA.userId, PageRequest.of(0, 10))
                .getContent();
        assertThat(notifications).anyMatch(n -> "SCHEDULED_TRANSFER_FAILED".equals(n.getEventType()));
        verify(javaMailSender, atLeastOnce()).send(any(SimpleMailMessage.class));

        PageSlice<ScheduledTransferResponse> listed = restTestClient.get()
                .uri("/api/v1/scheduled-transfers?page=0&size=10")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<PageSlice<ScheduledTransferResponse>>() {})
                .returnResult()
                .getResponseBody();
        assertThat(listed).isNotNull();
        assertThat(listed.totalElements()).isEqualTo(2);
    }

    private void makeDue(String publicId, Instant nextRunAt) {
        ScheduledTransfer st = scheduledTransferRepository.findAll().stream()
                .filter(item -> item.getPublicId().equals(publicId))
                .findFirst()
                .orElseThrow();
        st.claimLeaseUntil(nextRunAt);
        scheduledTransferRepository.saveAndFlush(st);
    }

    private List<AccountResponse> fetchAccounts(String token) {
        return restTestClient.get()
                .uri("/api/v1/accounts")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<List<AccountResponse>>() {})
                .returnResult()
                .getResponseBody();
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

        List<AccountResponse> accounts = fetchAccounts(token);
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
