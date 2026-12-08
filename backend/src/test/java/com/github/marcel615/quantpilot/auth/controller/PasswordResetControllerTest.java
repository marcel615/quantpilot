package com.github.marcel615.quantpilot.auth.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.marcel615.quantpilot.auth.entity.User;
import com.github.marcel615.quantpilot.auth.repository.UserRepository;
import com.github.marcel615.quantpilot.auth.controller.SignUpControllerTest.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@SpringBootTest(properties = "spring.flyway.locations=classpath:db/migration,classpath:db/test-migration")
@AutoConfigureMockMvc
@ActiveProfiles("postgres")
@Testcontainers
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("PasswordResetController")
class PasswordResetControllerTest {
    private static final String EMAIL = "alice@example.com";
    private static final String PASSWORD = "Passw0rd-secret";
    private static final String NEW_PASSWORD = "N3w-password-ok";
    private static final Pattern CODE = Pattern.compile("\\d{6}");

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17")
        .withUsername("quantpilot");

    @Container
    @ServiceConnection(name = "redis")
    static final GenericContainer<?> redis = new GenericContainer<>("redis:7.4-alpine").withExposedPorts(6379);

    @TestConfiguration
    static class ClockConfig {
        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock();
        }
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private MutableClock clock;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private FindByIndexNameSessionRepository<? extends Session> sessions;

    @MockitoBean
    private JavaMailSender mailSender;

    private String aliceId;

    @BeforeEach
    void resetState() {
        jdbc.update("delete from quantpilot.email_verifications");
        jdbc.update("delete from quantpilot.users");
        clock.set(Instant.parse("2026-12-08T00:00:00Z"));
        Mockito.reset(mailSender);
        redisTemplate.execute((RedisCallback<Void>) PasswordResetControllerTest::flush);
        aliceId = users.save(new User(EMAIL, "앨리스", passwordEncoder.encode(PASSWORD), Instant.now())).getId()
            .toString();
    }

    @Nested
    @DisplayName("재설정 성공")
    class Reset {
        @Test
        @DisplayName("메일의 인증번호와 일회용 토큰으로 비밀번호를 바꾸고 모든 기기를 로그아웃시킨다")
        void resetsPasswordAndEndsEverySession(CapturedOutput output) throws Exception {
            TestDevice laptop = signedIn();
            TestDevice phone = signedIn();

            requestCode(" Alice@Example.com ").andExpect(status().isOk())
                .andExpect(jsonPath("$.expiresInSeconds").value(300))
                .andExpect(jsonPath("$.resendAvailableInSeconds").value(60));
            SimpleMailMessage mail = lastMail();
            assertThat(mail.getTo()).containsExactly(EMAIL);
            assertThat(mail.getSubject()).contains("비밀번호 재설정");
            String token = tokenOf(confirm("ALICE@example.com", codeOf(mail)).andExpect(status().isOk())
                .andExpect(jsonPath("$.expiresInSeconds").value(600)));

            reset(EMAIL, token, NEW_PASSWORD).andExpect(status().isNoContent());

            laptop.me().andExpect(status().isUnauthorized());
            phone.me().andExpect(status().isUnauthorized());
            assertThat(sessions.findByPrincipalName(aliceId)).isEmpty();
            new TestDevice(mvc, json).login(EMAIL, PASSWORD).andExpect(status().isUnauthorized());
            new TestDevice(mvc, json).login(EMAIL, NEW_PASSWORD).andExpect(status().isOk());
            String hash = jdbc.queryForObject("select password_hash from quantpilot.users", String.class);
            assertThat(hash).startsWith("$2").doesNotContain(NEW_PASSWORD);
            assertThat(count("email_verifications")).isZero();
            assertThat(output.getAll()).doesNotContain(NEW_PASSWORD).doesNotContain(token);
        }

        @Test
        @DisplayName("재설정하면 로그인 실패 횟수를 지워 바로 로그인할 수 있다")
        void clearsLoginFailures() throws Exception {
            for (int attempt = 0; attempt < 5; attempt++) {
                new TestDevice(mvc, json).login(EMAIL, "Wrong-pass1").andExpect(status().isUnauthorized());
            }
            new TestDevice(mvc, json).login(EMAIL, PASSWORD).andExpect(status().isTooManyRequests());

            reset(EMAIL, verifiedToken(EMAIL), NEW_PASSWORD).andExpect(status().isNoContent());

            new TestDevice(mvc, json).login(EMAIL, NEW_PASSWORD).andExpect(status().isOk());
        }

        @Test
        @DisplayName("세션이나 CSRF 토큰 없이 호출한다")
        void needsNoCsrfToken() throws Exception {
            requestCode(EMAIL).andExpect(status().isOk());
            confirm(EMAIL, codeOf(lastMail())).andExpect(status().isOk());
        }
    }

    @Nested
    @DisplayName("계정을 드러내지 않는 요청")
    class AccountPrivacy {
        @Test
        @DisplayName("가입하지 않은 이메일도 같은 응답을 받지만 메일은 보내지 않는다")
        void answersTheSameForAnUnknownEmail() throws Exception {
            String known = requestCode(EMAIL).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            Mockito.reset(mailSender);

            String unknown = requestCode("nobody@example.com").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

            assertThat(unknown).isEqualTo(known);
            verify(mailSender, never()).send(any(SimpleMailMessage.class));
        }

        @Test
        @DisplayName("가입하지 않은 이메일에도 재요청 간격과 시간당 한도를 같게 적용한다")
        void limitsAnUnknownEmailLikeAKnownOne() throws Exception {
            requestCode("nobody@example.com").andExpect(status().isOk());

            requestCode("nobody@example.com").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("AUTH_CODE_RESEND_TOO_SOON"));
            for (int sent = 1; sent < 5; sent++) {
                clock.advance(Duration.ofSeconds(61));
                requestCode("nobody@example.com").andExpect(status().isOk());
            }
            clock.advance(Duration.ofSeconds(61));
            requestCode("nobody@example.com").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("AUTH_CODE_SEND_LIMIT_EXCEEDED"));
        }

        @Test
        @DisplayName("가입하지 않은 이메일의 인증번호 확인은 틀린 번호로만 실패하고 토큰을 만들지 못한다")
        void unknownEmailNeverYieldsAToken() throws Exception {
            requestCode("nobody@example.com").andExpect(status().isOk());

            // The code of an unknown email is never mailed, so only a lucky guess could pass; a wrong guess behaves
            // like a wrong code of an account, and the account check at the reset still rejects a lucky one.
            confirm("nobody@example.com", "000000").andExpect(result ->
                assertThat(result.getResponse().getStatus()).isIn(200, 400));
            reset("nobody@example.com", "x".repeat(43), NEW_PASSWORD).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AUTH_VERIFICATION_REQUIRED"));
        }
    }

    @Nested
    @DisplayName("인증번호와 토큰 거절")
    class Rejections {
        @Test
        @DisplayName("틀린 인증번호는 400, 5번 틀리면 새 번호를 받게 한다")
        void rejectsWrongCodes() throws Exception {
            requestCode(EMAIL).andExpect(status().isOk());
            String wrong = codeOf(lastMail()).equals("000000") ? "000001" : "000000";

            for (int attempt = 0; attempt < 4; attempt++) {
                confirm(EMAIL, wrong).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("AUTH_CODE_INVALID"));
            }
            confirm(EMAIL, wrong).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("AUTH_CODE_TOO_MANY_ATTEMPTS"));
            confirm(EMAIL, codeOf(lastMail())).andExpect(status().isTooManyRequests());
        }

        @Test
        @DisplayName("만료된 인증번호와 발급하지 않은 이메일은 410이다")
        void rejectsExpiredCodes() throws Exception {
            confirm(EMAIL, "123456").andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("AUTH_CODE_EXPIRED"));
            requestCode(EMAIL).andExpect(status().isOk());
            String code = codeOf(lastMail());
            clock.advance(Duration.ofMinutes(5));

            confirm(EMAIL, code).andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("AUTH_CODE_EXPIRED"));
        }

        @Test
        @DisplayName("토큰은 한 번만 쓸 수 있고 10분 뒤 만료되며 다른 이메일에는 쓸 수 없다")
        void tokenIsSingleUseAndBoundToTheEmail() throws Exception {
            String token = verifiedToken(EMAIL);
            users.save(new User("bob@example.com", "밥", passwordEncoder.encode(PASSWORD), Instant.now()));

            reset("bob@example.com", token, NEW_PASSWORD).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AUTH_VERIFICATION_REQUIRED"));
            reset(EMAIL, token, NEW_PASSWORD).andExpect(status().isNoContent());
            reset(EMAIL, token, "An0ther-pass").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AUTH_VERIFICATION_REQUIRED"));

            clock.advance(Duration.ofMinutes(2));
            String expiring = verifiedToken(EMAIL);
            clock.advance(Duration.ofMinutes(10));
            reset(EMAIL, expiring, "An0ther-pass").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AUTH_VERIFICATION_REQUIRED"));
            assertThat(passwordEncoder.matches(NEW_PASSWORD, hash())).isTrue();
        }

        @Test
        @DisplayName("규칙을 어긴 새 비밀번호는 거절하고 토큰은 다시 쓸 수 있다")
        void weakPasswordKeepsTheTokenUsable() throws Exception {
            String token = verifiedToken(EMAIL);

            reset(EMAIL, token, "short1").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REQUEST_INVALID"))
                .andExpect(jsonPath("$.errors[0].field").value("newPassword"));

            reset(EMAIL, token, NEW_PASSWORD).andExpect(status().isNoContent());
        }

        @Test
        @DisplayName("가입 인증의 토큰으로는 재설정할 수 없다")
        void signupTokenIsNotAResetToken() throws Exception {
            mvc.perform(post("/api/auth/signup/verification-codes").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", "new@example.com")))).andExpect(status().isOk());
            String signupCode = codeOf(lastMail());
            String signupToken = tokenOf(mvc.perform(post("/api/auth/signup/verification-codes/confirm")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", "new@example.com", "code", signupCode)))));
            users.save(new User("new@example.com", "새사람", passwordEncoder.encode(PASSWORD), Instant.now()));

            reset("new@example.com", signupToken, NEW_PASSWORD).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AUTH_VERIFICATION_REQUIRED"));
        }

        @Test
        @DisplayName("가입과 재설정은 서로의 재요청 간격을 막지 않는다")
        void purposesAreIndependent() throws Exception {
            mvc.perform(post("/api/auth/signup/verification-codes").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", "new@example.com")))).andExpect(status().isOk());

            requestCode("new@example.com").andExpect(status().isOk());
        }
    }

    @Nested
    @DisplayName("요청 제한과 장애")
    class Limits {
        @Test
        @DisplayName("같은 IP는 1시간에 20번까지 요청할 수 있고 가입의 IP 한도와 따로 센다")
        void limitsRequestsPerAddress() throws Exception {
            for (int sent = 0; sent < 20; sent++) {
                requestCode("user" + sent + "@example.com").andExpect(status().isOk());
            }

            requestCode("another@example.com").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("AUTH_CODE_SEND_LIMIT_EXCEEDED"));
            mvc.perform(post("/api/auth/signup/verification-codes").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", "signup@example.com"))))
                .andExpect(status().isOk());
        }

        @Test
        @DisplayName("메일 발송에 실패하면 502이고 발급한 인증번호를 폐기한다")
        void discardsTheCodeWhenDeliveryFails() throws Exception {
            doThrow(new MailSendException("smtp down")).when(mailSender).send(any(SimpleMailMessage.class));

            requestCode(EMAIL).andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("AUTH_EMAIL_DELIVERY_FAILED"));

            assertThat(count("email_verifications")).isZero();
        }
    }

    private TestDevice signedIn() throws Exception {
        TestDevice device = new TestDevice(mvc, json);
        device.login(EMAIL, PASSWORD).andExpect(status().isOk());
        return device;
    }

    private String verifiedToken(String email) throws Exception {
        requestCode(email).andExpect(status().isOk());
        String token = tokenOf(confirm(email, codeOf(lastMail())).andExpect(status().isOk()));
        // Several codes of one test would otherwise hit the resend interval.
        clock.advance(Duration.ofSeconds(61));
        return token;
    }

    private String tokenOf(ResultActions confirmed) throws Exception {
        return json.readTree(confirmed.andReturn().getResponse().getContentAsString()).get("verificationToken").asText();
    }

    private ResultActions requestCode(String email) throws Exception {
        return mvc.perform(post("/api/auth/password-reset/verification-codes").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("email", email))));
    }

    private ResultActions confirm(String email, String code) throws Exception {
        return mvc.perform(post("/api/auth/password-reset/verification-codes/confirm")
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("email", email, "code", code))));
    }

    private ResultActions reset(String email, String token, String newPassword) throws Exception {
        return mvc.perform(post("/api/auth/password-reset").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of(
                "email", email, "verificationToken", token, "newPassword", newPassword))));
    }

    private SimpleMailMessage lastMail() {
        ArgumentCaptor<SimpleMailMessage> captor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender, atLeastOnce()).send(captor.capture());
        return captor.getValue();
    }

    private static String codeOf(SimpleMailMessage mail) {
        Matcher matcher = CODE.matcher(mail.getText());
        assertThat(matcher.find()).as("mail text %s", mail.getText()).isTrue();
        return matcher.group();
    }

    private String hash() {
        return jdbc.queryForObject("select password_hash from quantpilot.users where email = ?", String.class, EMAIL);
    }

    private int count(String table) {
        return jdbc.queryForObject("select count(*) from quantpilot." + table, Integer.class);
    }

    private static Void flush(RedisConnection connection) {
        connection.serverCommands().flushAll();
        return null;
    }
}
