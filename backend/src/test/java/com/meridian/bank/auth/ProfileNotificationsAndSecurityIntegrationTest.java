package com.meridian.bank.auth;

import com.meridian.bank.account.dto.KycDecisionRequest;
import com.meridian.bank.account.dto.KycDocumentResponse;
import com.meridian.bank.account.entity.KycReviewStatus;
import com.meridian.bank.auth.dto.AuthTokenResponse;
import com.meridian.bank.auth.dto.ChangePasswordRequest;
import com.meridian.bank.auth.dto.ForgotPasswordRequest;
import com.meridian.bank.auth.dto.LoginRequest;
import com.meridian.bank.auth.dto.MessageResponse;
import com.meridian.bank.auth.dto.ProfileResponse;
import com.meridian.bank.auth.dto.RegisterRequest;
import com.meridian.bank.auth.dto.ResetPasswordRequest;
import com.meridian.bank.auth.dto.ResetPinWithOtpRequest;
import com.meridian.bank.auth.dto.SessionItemResponse;
import com.meridian.bank.auth.dto.SetTransactionPinRequest;
import com.meridian.bank.auth.dto.UpdateProfileRequest;
import com.meridian.bank.auth.dto.VerifyOtpRequest;
import com.meridian.bank.auth.entity.CustomerProfile;
import com.meridian.bank.auth.entity.OtpPurpose;
import com.meridian.bank.auth.entity.Role;
import com.meridian.bank.auth.entity.RoleName;
import com.meridian.bank.auth.entity.User;
import com.meridian.bank.auth.entity.UserStatus;
import com.meridian.bank.auth.event.OtpEmailRequestedEvent;
import com.meridian.bank.auth.repository.CustomerProfileRepository;
import com.meridian.bank.auth.repository.RoleRepository;
import com.meridian.bank.auth.repository.UserRepository;
import com.meridian.bank.common.filter.RateLimitFilter;
import com.meridian.bank.notification.dto.NotificationResponse;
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
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@ActiveProfiles("test")
@Import(ProfileNotificationsAndSecurityIntegrationTest.OtpConfig.class)
class ProfileNotificationsAndSecurityIntegrationTest {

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
    private CustomerProfileRepository profileRepository;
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
    void profileUpdateNotificationsPinResetSessionsChangePasswordAndForgotResetFlowWork() throws Exception {
        String empEmail = "emp-m9-" + System.nanoTime() + "@example.com";
        seedEmployee(empEmail);
        String empToken = login(empEmail, "Staff!2026Strong");

        String emailA = "cust-m9a-" + System.nanoTime() + "@example.com";
        String tokenA = registerVerifyLogin(emailA, "Strong!2026Pass");
        Long userAId = userRepository.findByEmailIgnoreCaseAndDeletedFalse(emailA).orElseThrow().getId();

        String emailB = "cust-m9b-" + System.nanoTime() + "@example.com";
        String tokenB = registerVerifyLogin(emailB, "Strong!2026Pass");

        // Trigger KYC approval notification for Customer A.
        uploadAndApproveKyc(tokenA, empToken);
        Thread.sleep(250);

        // Notifications list + unread count + mark read + cross-user 404 isolation + mark all read.
        Map<String, Long> unreadRes = restTestClient.get()
                .uri("/api/v1/notifications/unread-count")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                .exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<Map<String, Long>>() {})
                .returnResult()
                .getResponseBody();
        assertThat(unreadRes).isNotNull();
        assertThat(unreadRes.get("unreadCount")).isGreaterThanOrEqualTo(1L);

        Map<String, Object> notifPage = restTestClient.get()
                .uri("/api/v1/notifications?page=0&size=10")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                .exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<Map<String, Object>>() {})
                .returnResult()
                .getResponseBody();
        assertThat(notifPage).isNotNull();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> notifItems = (List<Map<String, Object>>) notifPage.get("content");
        assertThat(notifItems).isNotEmpty();
        String firstNotifId = (String) notifItems.get(0).get("publicId");

        // Cross-user mark-read must return 404.
        restTestClient.patch()
                .uri("/api/v1/notifications/" + firstNotifId + "/read")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB)
                .exchange()
                .expectStatus().isNotFound();

        NotificationResponse readOne = restTestClient.patch()
                .uri("/api/v1/notifications/" + firstNotifId + "/read")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                .exchange()
                .expectStatus().isOk()
                .expectBody(NotificationResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(readOne).isNotNull();
        assertThat(readOne.read()).isTrue();

        restTestClient.patch()
                .uri("/api/v1/notifications/read-all")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                .exchange()
                .expectStatus().isOk();

        // Update personal details and verify security event appears in profile.
        ProfileResponse updatedProfile = restTestClient.put()
                .uri("/api/v1/profile")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                .body(new UpdateProfileRequest(
                        "Aditi",
                        "Menon",
                        "9876543219",
                        LocalDate.of(1994, 5, 14),
                        "42 MG Road, Indiranagar",
                        "Bengaluru",
                        "Karnataka",
                        "560038"
                ))
                .exchange()
                .expectStatus().isOk()
                .expectBody(ProfileResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(updatedProfile).isNotNull();
        assertThat(updatedProfile.city()).isEqualTo("Bengaluru");
        assertThat(updatedProfile.postalCode()).isEqualTo("560038");
        assertThat(updatedProfile.recentSecurityEvents()).anyMatch(e -> "PROFILE_UPDATED".equals(e.action()));

        // Set PIN, simulate locked PIN, then unlock/reset via OTP.
        restTestClient.post()
                .uri("/api/v1/security/pin")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                .body(new SetTransactionPinRequest("4829", null))
                .exchange()
                .expectStatus().isOk();

        CustomerProfile lockedProfile = profileRepository.findByUserId(userAId).orElseThrow();
        lockedProfile.setPinLocked(true);
        lockedProfile.setPinFailedAttempts(3);
        profileRepository.save(lockedProfile);

        restTestClient.post()
                .uri("/api/v1/security/pin/reset-otp")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                .exchange()
                .expectStatus().isOk();

        String pinOtp = otpCapture.getOtp(emailA, OtpPurpose.PIN_RESET);
        assertThat(pinOtp).isNotBlank();

        restTestClient.post()
                .uri("/api/v1/security/pin/reset")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                .body(new ResetPinWithOtpRequest(pinOtp, "7391"))
                .exchange()
                .expectStatus().isOk();

        ProfileResponse afterPinReset = restTestClient.get()
                .uri("/api/v1/profile")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                .exchange()
                .expectStatus().isOk()
                .expectBody(ProfileResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(afterPinReset).isNotNull();
        assertThat(afterPinReset.pinSet()).isTrue();
        assertThat(afterPinReset.pinLocked()).isFalse();

        // Active sessions list & single session revocation.
        List<SessionItemResponse> sessions = restTestClient.get()
                .uri("/api/v1/security/sessions")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                .exchange()
                .expectStatus().isOk()
                .expectBody(new ParameterizedTypeReference<List<SessionItemResponse>>() {})
                .returnResult()
                .getResponseBody();
        assertThat(sessions).isNotNull().isNotEmpty();

        restTestClient.delete()
                .uri("/api/v1/security/sessions/" + sessions.get(0).id())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                .exchange()
                .expectStatus().isNoContent();

        // Change password rejects wrong current password, succeeds with valid new password.
        restTestClient.post()
                .uri("/api/v1/profile/change-password")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                .body(new ChangePasswordRequest("Wrong!2026Password", "NewStrong!2026Pass"))
                .exchange()
                .expectStatus().isBadRequest();

        restTestClient.post()
                .uri("/api/v1/profile/change-password")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                .body(new ChangePasswordRequest("Strong!2026Pass", "NewStrong!2026Pass"))
                .exchange()
                .expectStatus().isOk();

        rateLimitFilter.clearBuckets();
        String reloggedToken = login(emailA, "NewStrong!2026Pass");
        assertThat(reloggedToken).isNotBlank();

        // Forgot & Reset Password flow returns identical message for unknown vs known email.
        MessageResponse unknownRes = restTestClient.post()
                .uri("/api/v1/auth/forgot-password")
                .body(new ForgotPasswordRequest("nobody-" + System.nanoTime() + "@example.com"))
                .exchange()
                .expectStatus().isAccepted()
                .expectBody(MessageResponse.class)
                .returnResult()
                .getResponseBody();
        MessageResponse knownRes = restTestClient.post()
                .uri("/api/v1/auth/forgot-password")
                .body(new ForgotPasswordRequest(emailA))
                .exchange()
                .expectStatus().isAccepted()
                .expectBody(MessageResponse.class)
                .returnResult()
                .getResponseBody();
        assertThat(unknownRes.message()).isEqualTo(knownRes.message());

        String pwOtp = otpCapture.getOtp(emailA, OtpPurpose.PASSWORD_RESET);
        assertThat(pwOtp).isNotBlank();

        restTestClient.post()
                .uri("/api/v1/auth/reset-password")
                .body(new ResetPasswordRequest(emailA, pwOtp, "FinalReset!2026Pass"))
                .exchange()
                .expectStatus().isOk();

        rateLimitFilter.clearBuckets();
        assertThat(login(emailA, "FinalReset!2026Pass")).isNotBlank();
    }

    private String registerVerifyLogin(String email, String password) {
        restTestClient.post()
                .uri("/api/v1/auth/register")
                .body(new RegisterRequest("Aditi", "Menon", email, "+919876543210", password))
                .exchange()
                .expectStatus().isCreated();

        restTestClient.post()
                .uri("/api/v1/auth/verify-otp")
                .body(new VerifyOtpRequest(email, otpCapture.getOtp(email, OtpPurpose.EMAIL_VERIFICATION)))
                .exchange()
                .expectStatus().isOk();

        return login(email, password);
    }

    private void uploadAndApproveKyc(String customerToken, String empToken) {
        MultiValueMap<String, Object> multipart = new LinkedMultiValueMap<>();
        multipart.add("documentType", "IDENTITY_CARD");
        multipart.add("documentNumberMasked", "XXXX5678");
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
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + customerToken)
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
            otps.put(event.recipientEmail().toLowerCase() + "|" + event.purpose().name(), event.otpCode());
        }

        public String getOtp(String email, OtpPurpose purpose) {
            return otps.get(email.toLowerCase() + "|" + purpose.name());
        }
    }
}
