package com.meridian.bank.transfer;

import com.meridian.bank.account.dto.AccountResponse;
import com.meridian.bank.account.dto.KycDecisionRequest;
import com.meridian.bank.account.dto.KycDocumentResponse;
import com.meridian.bank.account.dto.RevealAccountRequest;
import com.meridian.bank.account.dto.RevealAccountResponse;
import com.meridian.bank.account.entity.Account;
import com.meridian.bank.account.entity.KycReviewStatus;
import com.meridian.bank.account.repository.AccountRepository;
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
import com.meridian.bank.common.exception.BankException;
import com.meridian.bank.common.exception.ErrorCode;
import com.meridian.bank.common.filter.RateLimitFilter;
import com.meridian.bank.notification.repository.NotificationRepository;
import com.meridian.bank.transaction.dto.CashDeskRequest;
import com.meridian.bank.transaction.dto.TransactionSummaryResponse;
import com.meridian.bank.transaction.entity.LedgerEntry;
import com.meridian.bank.transaction.entity.LedgerEntryType;
import com.meridian.bank.transaction.entity.Transaction;
import com.meridian.bank.transaction.entity.TransactionStatus;
import com.meridian.bank.transaction.entity.TransactionType;
import com.meridian.bank.transaction.repository.LedgerEntryRepository;
import com.meridian.bank.transaction.repository.TransactionRepository;
import com.meridian.bank.transfer.dto.CreateTransferRequest;
import com.meridian.bank.transfer.dto.TransferLimitsResponse;
import com.meridian.bank.transfer.dto.TransferResponse;
import com.meridian.bank.transfer.service.TransferService;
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
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@ActiveProfiles("test")
@Import(TransferIntegrationTest.OtpConfig.class)
class TransferIntegrationTest {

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
    @Autowired
    private AccountRepository accountRepository;
    @Autowired
    private TransactionRepository transactionRepository;
    @Autowired
    private LedgerEntryRepository ledgerEntryRepository;
    @Autowired
    private NotificationRepository notificationRepository;
    @Autowired
    private TransferService transferService;

    @BeforeEach
    void setupClient() {
        restTestClient = RestTestClient.bindToServer()
                .baseUrl("http://localhost:" + port)
                .build();
        rateLimitFilter.clearBuckets();
    }

    @Test
    void workedExampleIdempotencyFailuresAndParallelConcurrencyHold() throws Exception {
        String empEmail = "emp-tx-" + System.nanoTime() + "@example.com";
        seedEmployee(empEmail);
        String employeeToken = login(empEmail, "Staff!2026Strong");

        String senderEmail = "sender-" + System.nanoTime() + "@example.com";
        CustomerSetup sender = createVerifiedCustomerWithFundedAccount(
                senderEmail, "Ananya", "Rao", "4829", "50000.00", employeeToken
        );

        String receiverEmail = "receiver-" + System.nanoTime() + "@example.com";
        CustomerSetup receiver = createVerifiedCustomerWithFundedAccount(
                receiverEmail, "Vikram", "Nair", "7391", "20000.00", employeeToken
        );

        // Sender adds Receiver as beneficiary (initially PENDING due to cooling period).
        BeneficiaryResponse pendingBen = restTestClient.post()
                .uri("/api/v1/beneficiaries")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sender.token)
                .body(new CreateBeneficiaryRequest("Vikram Nair", receiver.accountNumber, "MTBK0000001", "Vikram"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(BeneficiaryResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(pendingBen).isNotNull();
        assertThat(pendingBen.status()).isEqualTo(BeneficiaryStatus.PENDING);

        // Transfer while cooling period is active must fail with 400 ILLEGAL_ACCOUNT_STATE.
        restTestClient.post()
                .uri("/api/v1/transfers")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sender.token)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .body(new CreateTransferRequest(sender.accountPublicId, pendingBen.publicId(), null, "5000.00", "Blocked", "Transfer", "4829"))
                .exchange()
                .expectStatus().isBadRequest();

        // Backdate cooling window so beneficiary activates on next transfer check.
        Beneficiary senderBen = beneficiaryRepository.findByPublicIdAndUserIdAndDeletedFalse(pendingBen.publicId(), sender.userId).orElseThrow();
        senderBen.setActiveAfter(Instant.now().minusSeconds(60));
        beneficiaryRepository.save(senderBen);

        // Execute Section 6 Worked Example: 50,000 -> 45,000; 20,000 -> 25,000; transfer 5,000.
        String idempotencyKey = UUID.randomUUID().toString();
        CreateTransferRequest workedRequest = new CreateTransferRequest(
                sender.accountPublicId,
                pendingBen.publicId(),
                null,
                "5000.00",
                "Monthly retainer",
                "Services",
                "4829"
        );

        TransferResponse firstResponse = restTestClient.post()
                .uri("/api/v1/transfers")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sender.token)
                .header("Idempotency-Key", idempotencyKey)
                .body(workedRequest)
                .exchange()
                .expectStatus().isCreated()
                .expectBody(TransferResponse.class)
                .returnResult()
                .getResponseBody();

        assertThat(firstResponse).isNotNull();
        assertThat(firstResponse.reference()).matches("^TXN-\\d{8}-[A-Z0-9]{10}$");
        assertThat(firstResponse.status()).isEqualTo(TransactionStatus.COMPLETED);
        assertThat(firstResponse.amount()).isEqualTo("5000.00");
        assertThat(firstResponse.balanceAfter()).isEqualTo("45000.00");

        // Replay identical Idempotency-Key -> same reference, only 1 debit.
        TransferResponse replayResponse = restTestClient.post()
                .uri("/api/v1/transfers")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sender.token)
                .header("Idempotency-Key", idempotencyKey)
                .body(workedRequest)
                .exchange()
                .expectStatus().isCreated()
                .expectBody(TransferResponse.class)
                .returnResult()
                .getResponseBody();

        assertThat(replayResponse).isNotNull();
        assertThat(replayResponse.reference()).isEqualTo(firstResponse.reference());

        // Same Idempotency-Key with altered amount -> 422.
        restTestClient.post()
                .uri("/api/v1/transfers")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sender.token)
                .header("Idempotency-Key", idempotencyKey)
                .body(new CreateTransferRequest(sender.accountPublicId, pendingBen.publicId(), null, "5100.00", "Monthly retainer", "Services", "4829"))
                .exchange()
                .expectStatus().isEqualTo(422);

        Account senderDb = accountRepository.findByPublicIdAndUserId(sender.accountPublicId, sender.userId).orElseThrow();
        Account receiverDb = accountRepository.findByPublicIdAndUserId(receiver.accountPublicId, receiver.userId).orElseThrow();
        assertThat(senderDb.getBalance()).isEqualByComparingTo("45000.00");
        assertThat(receiverDb.getBalance()).isEqualByComparingTo("25000.00");

        // Verify balanced ledger entries & transaction history & limits endpoints.
        Transaction workedTx = transactionRepository.findByReference(firstResponse.reference()).orElseThrow();
        List<LedgerEntry> workedLines = ledgerEntryRepository.findByTransactionIdOrderByIdAsc(workedTx.getId());
        assertThat(workedLines).hasSize(2);
        assertThat(workedLines.get(0).getEntryType()).isEqualTo(LedgerEntryType.DEBIT);
        assertThat(workedLines.get(0).getBalanceAfter()).isEqualByComparingTo("45000.00");
        assertThat(workedLines.get(1).getEntryType()).isEqualTo(LedgerEntryType.CREDIT);
        assertThat(workedLines.get(1).getBalanceAfter()).isEqualByComparingTo("25000.00");

        TransferLimitsResponse limits = restTestClient.get()
                .uri("/api/v1/transfers/limits")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sender.token)
                .exchange()
                .expectStatus().isOk()
                .expectBody(TransferLimitsResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(limits).isNotNull();
        assertThat(limits.dailyUsed()).isEqualTo("5000.00");
        assertThat(limits.dailyRemaining()).isEqualTo("195000.00");

        // Minimum balance breach fails and records FAILED transaction row in REQUIRES_NEW.
        restTestClient.post()
                .uri("/api/v1/transfers")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sender.token)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .body(new CreateTransferRequest(sender.accountPublicId, pendingBen.publicId(), null, "44500.00", "Breach", "Transfer", "4829"))
                .exchange()
                .expectStatus().isBadRequest();

        List<Transaction> senderTxs = transactionRepository.findByAccountId(senderDb.getId(), org.springframework.data.domain.PageRequest.of(0, 20)).getContent();
        assertThat(senderTxs).anyMatch(t -> t.getStatus() == TransactionStatus.FAILED && ErrorCode.MINIMUM_BALANCE_BREACH.name().equals(t.getFailureCode()));

        // Wait briefly for AFTER_COMMIT async notifications.
        Thread.sleep(300);
        assertThat(notificationRepository.countByUserIdAndReadFalse(sender.userId)).isGreaterThanOrEqualTo(1);
        assertThat(notificationRepository.countByUserIdAndReadFalse(receiver.userId)).isGreaterThanOrEqualTo(1);

        // Concurrency test A: 50 parallel ₹100 transfers from ₹3,000 account -> exactly 20 succeed, final ₹1,000.
        String raceSenderEmail = "race-sender-" + System.nanoTime() + "@example.com";
        CustomerSetup raceSender = createVerifiedCustomerWithFundedAccount(
                raceSenderEmail, "Race", "Sender", "4829", "3000.00", employeeToken
        );
        Beneficiary raceBen = new Beneficiary(
                userRepository.findById(raceSender.userId).orElseThrow(),
                "Vikram Nair",
                receiver.accountNumber,
                "MTBK0000001",
                "Race",
                Instant.now().minusSeconds(60)
        );
        raceBen.setStatus(BeneficiaryStatus.ACTIVE);
        raceBen = beneficiaryRepository.save(raceBen);

        runParallelMinimumBalanceRace(raceSender, raceBen.getPublicId(), receiver);

        // Concurrency test B: 40 simultaneous A->B and 40 simultaneous B->A transfers with zero deadlocks & preserved sum.
        Beneficiary revBen = new Beneficiary(
                userRepository.findById(receiver.userId).orElseThrow(),
                "Ananya Rao",
                sender.accountNumber,
                "MTBK0000001",
                "Ananya",
                Instant.now().minusSeconds(60)
        );
        revBen.setStatus(BeneficiaryStatus.ACTIVE);
        revBen = beneficiaryRepository.save(revBen);

        runBidirectionalDeadlockTest(sender, pendingBen.publicId(), receiver, revBen.getPublicId());

        rateLimitFilter.clearBuckets();

        // Wrong PIN 3 times locks PIN persistently.
        for (int i = 0; i < 2; i++) {
            restTestClient.post()
                    .uri("/api/v1/transfers")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + sender.token)
                    .header("Idempotency-Key", UUID.randomUUID().toString())
                    .body(new CreateTransferRequest(sender.accountPublicId, pendingBen.publicId(), null, "10.00", "Pin test", "Transfer", "9999"))
                    .exchange()
                    .expectStatus().isBadRequest();
        }
        restTestClient.post()
                .uri("/api/v1/transfers")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sender.token)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .body(new CreateTransferRequest(sender.accountPublicId, pendingBen.publicId(), null, "10.00", "Pin test", "Transfer", "9999"))
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.LOCKED);

        // Allow async AFTER_COMMIT notification listeners to finish before container shutdown.
        Thread.sleep(500);
    }

    private void runParallelMinimumBalanceRace(CustomerSetup raceSender, String raceBenPublicId, CustomerSetup receiver) throws Exception {
        BigDecimal receiverBefore = accountRepository.findByPublicIdAndUserId(receiver.accountPublicId, receiver.userId).orElseThrow().getBalance();

        int threads = 50;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successCount = new AtomicInteger();
        AtomicInteger failureCount = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    transferService.transfer(
                            raceSender.userId,
                            UUID.randomUUID().toString(),
                            new CreateTransferRequest(raceSender.accountPublicId, raceBenPublicId, null, "100.00", "Race", "Transfer", "4829"),
                            "127.0.0.1"
                    );
                    successCount.incrementAndGet();
                } catch (BankException ex) {
                    failureCount.incrementAndGet();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }));
        }

        ready.await();
        start.countDown();
        for (Future<?> f : futures) {
            f.get();
        }
        pool.shutdown();

        assertThat(successCount.get()).isEqualTo(20);
        assertThat(failureCount.get()).isEqualTo(30);

        Account finalRaceSender = accountRepository.findByPublicIdAndUserId(raceSender.accountPublicId, raceSender.userId).orElseThrow();
        Account finalReceiver = accountRepository.findByPublicIdAndUserId(receiver.accountPublicId, receiver.userId).orElseThrow();
        assertThat(finalRaceSender.getBalance()).isEqualByComparingTo("1000.00");
        assertThat(finalReceiver.getBalance()).isEqualByComparingTo(receiverBefore.add(new BigDecimal("2000.00")));
        assertThat(ledgerEntryRepository.computeNetBalanceByAccountId(finalRaceSender.getId()))
                .isEqualByComparingTo(finalRaceSender.getBalance());
    }

    private void runBidirectionalDeadlockTest(
            CustomerSetup a,
            String benAToB,
            CustomerSetup b,
            String benBToA) throws Exception {
        Account acctABefore = accountRepository.findByPublicIdAndUserId(a.accountPublicId, a.userId).orElseThrow();
        Account acctBBefore = accountRepository.findByPublicIdAndUserId(b.accountPublicId, b.userId).orElseThrow();
        BigDecimal totalBefore = acctABefore.getBalance().add(acctBBefore.getBalance());

        int pairs = 30;
        ExecutorService pool = Executors.newFixedThreadPool(pairs * 2);
        CountDownLatch ready = new CountDownLatch(pairs * 2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Throwable>> futures = new ArrayList<>();

        for (int i = 0; i < pairs; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    transferService.transfer(
                            a.userId,
                            UUID.randomUUID().toString(),
                            new CreateTransferRequest(a.accountPublicId, benAToB, null, "10.00", "AB", "Transfer", "4829"),
                            "127.0.0.1"
                    );
                    return null;
                } catch (Throwable t) {
                    return t;
                }
            }));
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    transferService.transfer(
                            b.userId,
                            UUID.randomUUID().toString(),
                            new CreateTransferRequest(b.accountPublicId, benBToA, null, "10.00", "BA", "Transfer", "7391"),
                            "127.0.0.1"
                    );
                    return null;
                } catch (Throwable t) {
                    return t;
                }
            }));
        }

        ready.await();
        start.countDown();
        for (Future<Throwable> f : futures) {
            assertThat(f.get()).isNull();
        }
        pool.shutdown();

        Account acctAAfter = accountRepository.findByPublicIdAndUserId(a.accountPublicId, a.userId).orElseThrow();
        Account acctBAfter = accountRepository.findByPublicIdAndUserId(b.accountPublicId, b.userId).orElseThrow();
        assertThat(acctAAfter.getBalance().add(acctBAfter.getBalance())).isEqualByComparingTo(totalBefore);
        assertThat(ledgerEntryRepository.computeNetBalanceByAccountId(acctAAfter.getId()))
                .isEqualByComparingTo(acctAAfter.getBalance());
        assertThat(ledgerEntryRepository.computeNetBalanceByAccountId(acctBAfter.getId()))
                .isEqualByComparingTo(acctBAfter.getBalance());
    }

    private record CustomerSetup(Long userId, String token, String accountPublicId, String accountNumber) {
    }

    private CustomerSetup createVerifiedCustomerWithFundedAccount(
            String email,
            String firstName,
            String lastName,
            String pin,
            String initialDeposit,
            String employeeToken) {
        restTestClient.post()
                .uri("/api/v1/auth/register")
                .body(new RegisterRequest(firstName, lastName, email, "+919876543210", "Strong!2026Pass"))
                .exchange()
                .expectStatus().isCreated();

        String otp = otpCapture.getOtp(email);
        restTestClient.post()
                .uri("/api/v1/auth/verify-otp")
                .body(new VerifyOtpRequest(email, otp))
                .exchange()
                .expectStatus().isOk();

        String token = login(email, "Strong!2026Pass");
        Long userId = userRepository.findByEmailIgnoreCaseAndDeletedFalse(email).orElseThrow().getId();

        restTestClient.post()
                .uri("/api/v1/security/pin")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .body(new SetTransactionPinRequest(pin, null))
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
        HttpHeaders fileHeaders = new HttpHeaders();
        fileHeaders.setContentType(MediaType.IMAGE_PNG);
        multipart.add("file", new HttpEntity<>(pngBytes, fileHeaders));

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
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + employeeToken)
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
        String accountPublicId = accounts.get(0).publicId();

        RevealAccountResponse revealed = restTestClient.post()
                .uri("/api/v1/accounts/" + accountPublicId + "/reveal")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .body(new RevealAccountRequest(pin))
                .exchange()
                .expectStatus().isOk()
                .expectBody(RevealAccountResponse.class)
                .returnResult()
                .getResponseBody();

        restTestClient.post()
                .uri("/api/v1/transactions/deposit")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .body(new CashDeskRequest(accountPublicId, initialDeposit, "Initial funding", "Funding"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody(TransactionSummaryResponse.class);

        return new CustomerSetup(userId, token, accountPublicId, revealed.accountNumber());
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
