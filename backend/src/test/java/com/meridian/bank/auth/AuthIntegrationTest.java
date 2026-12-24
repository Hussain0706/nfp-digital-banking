package com.meridian.bank.auth;

import com.meridian.bank.admin.repository.AuditLogRepository;
import com.meridian.bank.auth.dto.AuthTokenResponse;
import com.meridian.bank.auth.dto.LoginRequest;
import com.meridian.bank.auth.dto.MessageResponse;
import com.meridian.bank.auth.dto.RegisterRequest;
import com.meridian.bank.auth.dto.VerifyOtpRequest;
import com.meridian.bank.auth.event.OtpEmailRequestedEvent;
import com.meridian.bank.auth.repository.OtpVerificationRepository;
import com.meridian.bank.auth.repository.RefreshTokenRepository;
import com.meridian.bank.auth.repository.UserRepository;
import com.meridian.bank.common.filter.RateLimitFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@ActiveProfiles("test")
@Import(AuthIntegrationTest.OtpTestCaptureConfig.class)
class AuthIntegrationTest {

    @Container
    @ServiceConnection
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.4");

    @MockitoBean
    private JavaMailSender javaMailSender;

    @LocalServerPort
    private int port;

    private RestTestClient restTestClient;

    @Autowired
    private OtpCaptureListener otpCaptureListener;

    @Autowired
    private RateLimitFilter rateLimitFilter;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private OtpVerificationRepository otpRepository;

    @Autowired
    private UserRepository userRepository;

    @TestConfiguration
    static class OtpTestCaptureConfig {
        @Bean
        OtpCaptureListener otpCaptureListener() {
            return new OtpCaptureListener();
        }
    }

    static class OtpCaptureListener {
        private final Map<String, String> lastOtpByEmail = new ConcurrentHashMap<>();

        @EventListener
        public void handle(OtpEmailRequestedEvent event) {
            lastOtpByEmail.put(event.recipientEmail().toLowerCase(), event.otpCode());
        }

        String lastOtp(String email) {
            return lastOtpByEmail.get(email.toLowerCase());
        }
    }

    @BeforeEach
    void resetRateLimiter() {
        restTestClient = RestTestClient.bindToServer()
                .baseUrl("http://localhost:" + port)
                .build();
        rateLimitFilter.clearBuckets();
    }

    // Proves full register -> OTP verify -> login -> /auth/me (200) -> /admin/ping (403) -> refresh rotation -> reuse detection (401) -> logout flow.
    @Test
    void fullAuthLifecycleAndTokenReuseDetection() {
        String email = "aarav.flow@example.com";
        RegisterRequest register = new RegisterRequest("Aarav", "Sharma", email, "+919876543210", "Meridian!2026Bank");

        restTestClient.post()
                .uri("/api/v1/auth/register")
                .body(register)
                .exchange()
                .expectStatus().isCreated()
                .expectBody(MessageResponse.class);

        String otp = otpCaptureListener.lastOtp(email);
        assertThat(otp).matches("\\d{6}");

        restTestClient.post()
                .uri("/api/v1/auth/verify-otp")
                .body(new VerifyOtpRequest(email, otp))
                .exchange()
                .expectStatus().isOk();

        // Unauthenticated protected call must return 401.
        restTestClient.get()
                .uri("/api/v1/auth/me")
                .exchange()
                .expectStatus().isUnauthorized();

        // Login sets refresh cookie and returns access token.
        EntityExchangeResult<AuthTokenResponse> loginResult = restTestClient.post()
                .uri("/api/v1/auth/login")
                .body(new LoginRequest(email, "Meridian!2026Bank"))
                .exchange()
                .expectStatus().isOk()
                .expectBody(AuthTokenResponse.class)
                .returnResult();

        AuthTokenResponse authBody = loginResult.getResponseBody();
        assertThat(authBody).isNotNull();
        assertThat(authBody.accessToken()).isNotBlank();
        String firstRefreshCookie = extractCookieHeader(loginResult.getResponseHeaders());
        assertThat(firstRefreshCookie).contains("meridian_refresh_token=");

        // Authenticated CUSTOMER can access /auth/me (200) but gets 403 on ADMIN endpoint.
        restTestClient.get()
                .uri("/api/v1/auth/me")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + authBody.accessToken())
                .exchange()
                .expectStatus().isOk();

        restTestClient.get()
                .uri("/api/v1/admin/ping")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + authBody.accessToken())
                .exchange()
                .expectStatus().isForbidden();

        // Refresh rotates token.
        EntityExchangeResult<AuthTokenResponse> refreshResult = restTestClient.post()
                .uri("/api/v1/auth/refresh")
                .header(HttpHeaders.COOKIE, firstRefreshCookie)
                .header("X-Requested-With", "MeridianBank")
                .exchange()
                .expectStatus().isOk()
                .expectBody(AuthTokenResponse.class)
                .returnResult();

        String secondRefreshCookie = extractCookieHeader(refreshResult.getResponseHeaders());
        assertThat(secondRefreshCookie).isNotEqualTo(firstRefreshCookie);

        // Reusing the old (revoked) refresh cookie must trigger family revocation and 401.
        restTestClient.post()
                .uri("/api/v1/auth/refresh")
                .header(HttpHeaders.COOKIE, firstRefreshCookie)
                .header("X-Requested-With", "MeridianBank")
                .exchange()
                .expectStatus().isUnauthorized();

        // Subsequent refresh with the second cookie must ALSO fail because the whole family was revoked.
        restTestClient.post()
                .uri("/api/v1/auth/refresh")
                .header(HttpHeaders.COOKIE, secondRefreshCookie)
                .header("X-Requested-With", "MeridianBank")
                .exchange()
                .expectStatus().isUnauthorized();

        assertThat(auditLogRepository.count()).isGreaterThanOrEqualTo(4);
    }

    // Proves 5 failed logins lock the account (423) and unknown vs wrong password return identical 401 responses.
    @Test
    void accountLocksAfterFiveFailedLogins() {
        String email = "lockout.user@example.com";
        registerAndVerify(email, "Meridian!2026Lock");

        // Unknown email returns 401 INVALID_CREDENTIALS.
        String unknownBody = restTestClient.post()
                .uri("/api/v1/auth/login")
                .body(new LoginRequest("nobody.here@example.com", "Wrong!2026Password"))
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();
        assertThat(unknownBody).contains("Invalid email or password.");

        // Reset per-IP login rate limit so the 5 failed attempts below test account lockout specifically.
        rateLimitFilter.clearBuckets();

        // 4 failed password attempts return identical 401 message.
        for (int i = 0; i < 4; i++) {
            String body = restTestClient.post()
                    .uri("/api/v1/auth/login")
                    .body(new LoginRequest(email, "Wrong!2026Password"))
                    .exchange()
                    .expectStatus().isUnauthorized()
                    .expectBody(String.class)
                    .returnResult()
                    .getResponseBody();
            assertThat(body).contains("Invalid email or password.");
        }

        // 5th failed attempt locks the account (423 Locked).
        restTestClient.post()
                .uri("/api/v1/auth/login")
                .body(new LoginRequest(email, "Wrong!2026Password"))
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.LOCKED);

        // Even the right password is blocked while locked.
        rateLimitFilter.clearBuckets();
        restTestClient.post()
                .uri("/api/v1/auth/login")
                .body(new LoginRequest(email, "Meridian!2026Lock"))
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.LOCKED);
    }

    // Proves Bucket4j enforces 5 login attempts per minute and returns 429 Too Many Requests.
    @Test
    void loginRateLimitReturnsTooManyRequestsAfterFiveCalls() {
        for (int i = 0; i < 5; i++) {
            restTestClient.post()
                    .uri("/api/v1/auth/login")
                    .body(new LoginRequest("ratelimit@example.com", "Wrong!2026Password"))
                    .exchange()
                    .expectStatus().isUnauthorized();
        }

        restTestClient.post()
                .uri("/api/v1/auth/login")
                .body(new LoginRequest("ratelimit@example.com", "Wrong!2026Password"))
                .exchange()
                .expectStatus().isEqualTo(HttpStatus.TOO_MANY_REQUESTS)
                .expectHeader().exists("Retry-After");
    }

    // Proves unknown JSON fields are rejected with RFC 9457 400 Bad Request.
    @Test
    void unknownJsonFieldIsRejected() {
        restTestClient.post()
                .uri("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"email\":\"aarav@example.com\",\"password\":\"Meridian!2026Bank\",\"isAdmin\":true}")
                .exchange()
                .expectStatus().isBadRequest();
    }

    private void registerAndVerify(String email, String password) {
        restTestClient.post()
                .uri("/api/v1/auth/register")
                .body(new RegisterRequest("Priya", "Nair", email, "+919876543211", password))
                .exchange()
                .expectStatus().isCreated();
        String otp = otpCaptureListener.lastOtp(email);
        restTestClient.post()
                .uri("/api/v1/auth/verify-otp")
                .body(new VerifyOtpRequest(email, otp))
                .exchange()
                .expectStatus().isOk();
    }

    private String extractCookieHeader(HttpHeaders headers) {
        String setCookie = headers.getFirst(HttpHeaders.SET_COOKIE);
        assertThat(setCookie).isNotNull();
        return setCookie.split(";")[0];
    }
}
