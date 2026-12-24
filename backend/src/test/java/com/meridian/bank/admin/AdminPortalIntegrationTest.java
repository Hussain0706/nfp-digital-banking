package com.meridian.bank.admin;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.meridian.bank.account.dto.AccountResponse;
import com.meridian.bank.account.dto.KycDecisionRequest;
import com.meridian.bank.account.dto.KycDocumentResponse;
import com.meridian.bank.account.dto.RevealAccountRequest;
import com.meridian.bank.account.dto.RevealAccountResponse;
import com.meridian.bank.account.entity.Account;
import com.meridian.bank.account.entity.KycReviewStatus;
import com.meridian.bank.account.repository.AccountRepository;
import com.meridian.bank.admin.dto.AdminDtos.AdminDashboardResponse;
import com.meridian.bank.admin.dto.AdminDtos.AdminUserItem;
import com.meridian.bank.admin.dto.AdminDtos.AuditLogItem;
import com.meridian.bank.admin.dto.AdminDtos.CreateEmployeeRequest;
import com.meridian.bank.admin.dto.AdminDtos.FinancialSummaryResponse;
import com.meridian.bank.admin.dto.AdminDtos.FraudAlertItem;
import com.meridian.bank.admin.dto.AdminDtos.ReconciliationResponse;
import com.meridian.bank.admin.dto.AdminDtos.ReviewFraudAlertRequest;
import com.meridian.bank.admin.dto.AdminDtos.SettingUpdateItem;
import com.meridian.bank.admin.dto.AdminDtos.SystemSettingItem;
import com.meridian.bank.admin.dto.AdminDtos.UpdateSystemSettingsRequest;
import com.meridian.bank.admin.dto.AdminDtos.UpdateUserStatusRequest;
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
import com.meridian.bank.fraud.entity.FraudAlert;
import com.meridian.bank.fraud.entity.FraudAlertStatus;
import com.meridian.bank.fraud.repository.FraudAlertRepository;
import com.meridian.bank.transaction.dto.CashDeskRequest;
import com.meridian.bank.transaction.dto.TransactionSummaryResponse;
import com.meridian.bank.transaction.entity.Transaction;
import com.meridian.bank.transaction.repository.TransactionRepository;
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

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@ActiveProfiles("test")
@Import(AdminPortalIntegrationTest.OtpConfig.class)
class AdminPortalIntegrationTest {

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
    private AccountRepository accountRepository;
    @Autowired
    private TransactionRepository transactionRepository;
    @Autowired
    private BeneficiaryRepository beneficiaryRepository;
    @Autowired
    private FraudAlertRepository fraudAlertRepository;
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
    void adminDashboardSettingsAuditLogsUsersFraudReconciliationAndReportsWork() {
        String empEmail = "emp-m11-" + System.nanoTime() + "@example.com";
        seedStaff(empEmail, RoleName.EMPLOYEE);
        String empToken = login(empEmail, "Staff!2026Strong");

        String adminEmail = "admin-m11-" + System.nanoTime() + "@example.com";
        User adminUser = seedStaff(adminEmail, RoleName.ADMIN);
        String adminToken = login(adminEmail, "Staff!2026Strong");

        String custAEmail = "cust-m11a-" + System.nanoTime() + "@example.com";
        CustomerSetup custA = createVerifiedFundedCustomer(custAEmail, "Rohan", "Mehta", empToken, "25000.00");

        String custBEmail = "cust-m11b-" + System.nanoTime() + "@example.com";
        CustomerSetup custB = createVerifiedFundedCustomer(custBEmail, "Neha", "Kapoor", empToken, "5000.00");

        // Customer A performs a withdrawal and an internal transfer so ledger + summary data exist.
        restTestClient.post()
                .uri("/api/v1/transactions/withdraw")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .body(new CashDeskRequest(custA.accountPublicId, "3000.00", "ATM withdrawal", "Cash"))
                .exchange()
                .expectStatus().isCreated();

        BeneficiaryResponse ben = restTestClient.post()
                .uri("/api/v1/beneficiaries")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .body(new CreateBeneficiaryRequest("Neha Kapoor", custB.accountNumber, "MTBK0000001", "Neha"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(BeneficiaryResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(ben).isNotNull();
        Beneficiary benEntity = beneficiaryRepository
                .findByPublicIdAndUserIdAndDeletedFalse(ben.publicId(), custA.userId)
                .orElseThrow();
        benEntity.setStatus(BeneficiaryStatus.ACTIVE);
        benEntity.setActiveAfter(Instant.now().minusSeconds(60));
        beneficiaryRepository.save(benEntity);

        TransferResponse transfer = restTestClient.post()
                .uri("/api/v1/transfers")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .body(new CreateTransferRequest(custA.accountPublicId, ben.publicId(), null, "4000.00", "Rent", "Housing", "4829"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(TransferResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(transfer).isNotNull();

        // Seed a simulated fraud alert linked to the transfer.
        Account acctA = accountRepository.findByPublicId(custA.accountPublicId).orElseThrow();
        Transaction transferTx = transactionRepository.findByReference(transfer.reference()).orElseThrow();
        FraudAlert seededAlert = fraudAlertRepository.saveAndFlush(
                new FraudAlert(acctA, transferTx, "VELOCITY_BURST_SIM", 78)
        );

        // Role enforcement: CUSTOMER and EMPLOYEE must receive 403 on admin endpoints.
        restTestClient.get()
                .uri("/api/v1/admin/dashboard")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + custA.token)
                .exchange()
                .expectStatus().isForbidden();
        restTestClient.get()
                .uri("/api/v1/admin/reconciliation")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + empToken)
                .exchange()
                .expectStatus().isForbidden();

        // 1. Dashboard totals & daily series.
        AdminDashboardResponse dashboard = restTestClient.get()
                .uri("/api/v1/admin/dashboard")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody(AdminDashboardResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(dashboard).isNotNull();
        assertThat(dashboard.totalUsers()).isGreaterThanOrEqualTo(4);
        assertThat(dashboard.totalSavingsAccounts()).isGreaterThanOrEqualTo(2);
        assertThat(dashboard.openFraudAlertsCount()).isGreaterThanOrEqualTo(1);
        assertThat(dashboard.dailyVolumeSeries()).hasSize(14);
        assertThat(dashboard.totalCustomerDeposits()).isEqualTo("27000.00");

        // 2. Reconciliation check verifies closed-loop double-entry invariants.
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

        // 3. Provision a new employee and verify login, then disable/re-enable and forbid self-disable.
        String provisionedEmail = "new-emp-" + System.nanoTime() + "@example.com";
        AdminUserItem newEmp = restTestClient.post()
                .uri("/api/v1/admin/employees")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .body(new CreateEmployeeRequest(provisionedEmail, "NewStaff!2026Pass", RoleName.EMPLOYEE))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(AdminUserItem.class)
                .returnResult()
                .getResponseBody();
        assertThat(newEmp).isNotNull();
        assertThat(newEmp.status()).isEqualTo(UserStatus.ACTIVE);
        assertThat(newEmp.roles()).containsExactly(RoleName.EMPLOYEE);
        assertThat(login(provisionedEmail, "NewStaff!2026Pass")).isNotBlank();

        // Admin cannot disable self (409 CONFLICT).
        restTestClient.patch()
                .uri("/api/v1/admin/users/" + adminUser.getPublicId() + "/status")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .body(new UpdateUserStatusRequest(UserStatus.DISABLED, "Self lock test"))
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.CONFLICT);

        // Disable provisioned employee -> disabled user status reflected -> re-enable.
        AdminUserItem disabledEmp = restTestClient.patch()
                .uri("/api/v1/admin/users/" + newEmp.publicId() + "/status")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .body(new UpdateUserStatusRequest(UserStatus.DISABLED, "Leave of absence"))
                .exchange()
                .expectStatus().isOk()
                .expectBody(AdminUserItem.class)
                .returnResult()
                .getResponseBody();
        assertThat(disabledEmp).isNotNull();
        assertThat(disabledEmp.status()).isEqualTo(UserStatus.DISABLED);

        AdminUserItem reenabledEmp = restTestClient.patch()
                .uri("/api/v1/admin/users/" + newEmp.publicId() + "/status")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .body(new UpdateUserStatusRequest(UserStatus.ACTIVE, "Returned to duty"))
                .exchange()
                .expectStatus().isOk()
                .expectBody(AdminUserItem.class)
                .returnResult()
                .getResponseBody();
        assertThat(reenabledEmp).isNotNull();
        assertThat(reenabledEmp.status()).isEqualTo(UserStatus.ACTIVE);

        // 4. Module 11 checkpoint: updating a system setting appears in audit logs.
        List<SystemSettingItem> updatedSettings = restTestClient.put()
                .uri("/api/v1/admin/settings")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .body(new UpdateSystemSettingsRequest(
                        List.of(new SettingUpdateItem("DEFAULT_DAILY_LIMIT", "250000.00")),
                        "Quarterly limit review"
                ))
                .exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<List<SystemSettingItem>>() {})
                .returnResult()
                .getResponseBody();
        assertThat(updatedSettings).isNotNull();
        assertThat(updatedSettings)
                .anyMatch(s -> s.settingKey().equals("DEFAULT_DAILY_LIMIT") && s.settingValue().equals("250000.00"));

        PageSlice<AuditLogItem> settingAuditLogs = restTestClient.get()
                .uri("/api/v1/admin/audit-logs?action=ADMIN_SETTING_UPDATED&entityType=SYSTEM_SETTING")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<PageSlice<AuditLogItem>>() {})
                .returnResult()
                .getResponseBody();
        assertThat(settingAuditLogs).isNotNull();
        assertThat(settingAuditLogs.content()).isNotEmpty();
        assertThat(settingAuditLogs.content().get(0).details()).contains("250000.00");
        assertThat(settingAuditLogs.content().get(0).reason()).isEqualTo("Quarterly limit review");

        // 5. Fraud alert review.
        FraudAlertItem reviewedAlert = restTestClient.patch()
                .uri("/api/v1/admin/fraud-alerts/" + seededAlert.getPublicId())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .body(new ReviewFraudAlertRequest(FraudAlertStatus.DISMISSED, "Verified legitimate rent payment"))
                .exchange()
                .expectStatus().isOk()
                .expectBody(FraudAlertItem.class)
                .returnResult()
                .getResponseBody();
        assertThat(reviewedAlert).isNotNull();
        assertThat(reviewedAlert.status()).isEqualTo(FraudAlertStatus.DISMISSED);

        // 6. Financial summary + CSV + customers/transactions search.
        FinancialSummaryResponse summary = restTestClient.get()
                .uri("/api/v1/admin/reports/summary")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody(FinancialSummaryResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(summary).isNotNull();
        assertThat(summary.totalDeposits()).isEqualTo("30000.00");
        assertThat(summary.totalWithdrawals()).isEqualTo("3000.00");
        assertThat(summary.totalInternalTransfers()).isEqualTo("4000.00");
        assertThat(summary.netCashFlow()).isEqualTo("27000.00");

        String csv = restTestClient.get()
                .uri("/api/v1/admin/reports/summary/csv")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();
        assertThat(csv).contains("Section,Metric,Count,Amount_INR");
        assertThat(csv).contains("INTERNAL_TRANSFER");

        PageSlice<Map<String, Object>> customersPage = restTestClient.get()
                .uri("/api/v1/admin/customers?q=Rohan")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<PageSlice<Map<String, Object>>>() {})
                .returnResult()
                .getResponseBody();
        assertThat(customersPage).isNotNull();
        assertThat(customersPage.totalElements()).isGreaterThanOrEqualTo(1);

        PageSlice<Map<String, Object>> txPage = restTestClient.get()
                .uri("/api/v1/admin/transactions?q=" + transfer.reference())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<PageSlice<Map<String, Object>>>() {})
                .returnResult()
                .getResponseBody();
        assertThat(txPage).isNotNull();
        assertThat(txPage.totalElements()).isEqualTo(1);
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

    private User seedStaff(String email, RoleName roleName) {
        return userRepository.findByEmailIgnoreCaseAndDeletedFalse(email).orElseGet(() -> {
            Role role = roleRepository.findByName(roleName).orElseThrow();
            User u = new User(email, passwordEncoder.encode("Staff!2026Strong"));
            u.setStatus(UserStatus.ACTIVE);
            u.addRole(role);
            return userRepository.saveAndFlush(u);
        });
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
