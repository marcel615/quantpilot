package com.github.marcel615.quantpilot.auth.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

// The persistence probe entity of PostgresPersistenceTest is scanned too, so its test-only table must exist.
@SpringBootTest(properties = "spring.flyway.locations=classpath:db/migration,classpath:db/test-migration")
@AutoConfigureMockMvc
@ActiveProfiles("postgres")
@Testcontainers
class SignUpControllerTest {
    private static final String PASSWORD = "Passw0rd-secret";
    private static final Instant START = Instant.parse("2026-12-08T00:00:00Z");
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
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @MockitoBean
    private JavaMailSender mailSender;

    @BeforeEach
    void resetState() {
        jdbc.update("delete from quantpilot.signup_verifications");
        jdbc.update("delete from quantpilot.users");
        clock.set(START);
        Mockito.reset(mailSender);
        // Attempt counters of the client address outlive a single test otherwise.
        redisTemplate.execute((RedisCallback<Void>) connection -> flush(connection));
    }

    @Nested
    @DisplayName("정상 가입")
    class SuccessfulSignUp {
        @Test
        @DisplayName("인증번호 확인 뒤 소문자 이메일과 BCrypt 해시로 회원을 저장한다")
        void registersUserWithNormalizedEmailAndHashedPassword() throws Exception {
            requestCode("  Alice@Example.COM ").andExpect(status().isOk())
                .andExpect(jsonPath("$.expiresInSeconds").value(300))
                .andExpect(jsonPath("$.resendAvailableInSeconds").value(60));
            SimpleMailMessage mail = lastMail();
            assertThat(mail.getTo()).containsExactly("alice@example.com");
            String code = codeOf(mail);

            String token = confirm("Alice@Example.com", code).andExpect(status().isOk())
                .andExpect(jsonPath("$.expiresInSeconds").value(600))
                .andReturn().getResponse().getContentAsString();
            String verificationToken = json.readTree(token).get("verificationToken").asText();

            signUp("ALICE@example.com", "앨리스", PASSWORD, verificationToken)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("alice@example.com"))
                .andExpect(jsonPath("$.nickname").value("앨리스"))
                .andExpect(jsonPath("$.password").doesNotExist());

            String hash = jdbc.queryForObject("select password_hash from quantpilot.users", String.class);
            assertThat(hash).startsWith("$2").doesNotContain(PASSWORD);
            assertThat(jdbc.queryForObject("select email from quantpilot.users", String.class))
                .isEqualTo("alice@example.com");
            assertThat(count("signup_verifications")).isZero();
        }
    }

    @Nested
    @DisplayName("이메일 인증 없는 가입")
    class WithoutVerification {
        @Test
        @DisplayName("발급하지 않은 인증 토큰은 거절하고 회원을 만들지 않는다")
        void rejectsUnknownToken() throws Exception {
            signUp("bob@example.com", "밥밥", PASSWORD, "never-issued-token")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AUTH_VERIFICATION_REQUIRED"));

            assertThat(count("users")).isZero();
        }

        @Test
        @DisplayName("다른 이메일의 인증 토큰은 거절한다")
        void rejectsTokenOfAnotherEmail() throws Exception {
            String token = verifiedToken("owner@example.com");

            signUp("thief@example.com", "도둑이", PASSWORD, token)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AUTH_VERIFICATION_REQUIRED"));

            assertThat(count("users")).isZero();
        }

        @Test
        @DisplayName("만료된 인증 토큰은 거절한다")
        void rejectsExpiredToken() throws Exception {
            String token = verifiedToken("late@example.com");
            clock.advance(Duration.ofMinutes(10).plusSeconds(1));

            signUp("late@example.com", "느림보", PASSWORD, token)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AUTH_VERIFICATION_REQUIRED"));

            assertThat(count("users")).isZero();
        }

        @Test
        @DisplayName("한 번 쓴 인증 토큰은 다시 쓸 수 없다")
        void rejectsReusedToken() throws Exception {
            String token = verifiedToken("once@example.com");
            signUp("once@example.com", "한번만", PASSWORD, token).andExpect(status().isCreated());

            signUp("once@example.com", "두번째", PASSWORD, token).andExpect(status().isBadRequest());

            assertThat(count("users")).isEqualTo(1);
        }

        @Test
        @DisplayName("인증번호를 확인하지 않은 채로는 가입할 수 없다")
        void rejectsRegistrationBeforeConfirmation() throws Exception {
            requestCode("pending@example.com").andExpect(status().isOk());

            signUp("pending@example.com", "대기중", PASSWORD, codeOf(lastMail()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AUTH_VERIFICATION_REQUIRED"));

            assertThat(count("users")).isZero();
        }
    }

    @Nested
    @DisplayName("인증번호 확인")
    class CodeConfirmation {
        @Test
        @DisplayName("틀린 번호는 거절하고 5회째 오입력에서 번호를 폐기한다")
        void invalidatesCodeAfterFiveWrongAttempts() throws Exception {
            requestCode("typo@example.com").andExpect(status().isOk());
            String code = codeOf(lastMail());
            String wrong = code.equals("000000") ? "111111" : "000000";

            for (int attempt = 1; attempt <= 4; attempt++) {
                confirm("typo@example.com", wrong)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("AUTH_CODE_INVALID"));
            }
            confirm("typo@example.com", wrong)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("AUTH_CODE_TOO_MANY_ATTEMPTS"));
            confirm("typo@example.com", code)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("AUTH_CODE_TOO_MANY_ATTEMPTS"));
        }

        @Test
        @DisplayName("같은 번호에 틀린 번호를 동시에 보내도 실패 횟수는 5회에서 멈춘다")
        void serializesConcurrentWrongAttempts() throws Exception {
            requestCode("race@example.com").andExpect(status().isOk());
            String code = codeOf(lastMail());
            String wrong = code.equals("000000") ? "111111" : "000000";
            ExecutorService executor = Executors.newFixedThreadPool(8);
            try {
                List<Callable<Integer>> attempts = java.util.stream.IntStream.range(0, 20)
                    .<Callable<Integer>>mapToObj(index -> () -> confirm("race@example.com", wrong)
                        .andReturn().getResponse().getStatus())
                    .toList();
                List<Integer> statuses = executor.invokeAll(attempts).stream().map(SignUpControllerTest::await).toList();

                assertThat(statuses).filteredOn(status -> status == 400).hasSize(4);
                assertThat(statuses).filteredOn(status -> status == 429).hasSize(16);
                assertThat(jdbc.queryForObject(
                    "select failed_attempts from quantpilot.signup_verifications where email = 'race@example.com'",
                    Integer.class)).isEqualTo(5);
                confirm("race@example.com", code).andExpect(status().isTooManyRequests());
            } finally {
                executor.shutdownNow();
            }
        }

        @Test
        @DisplayName("번호를 폐기한 뒤에도 새 번호를 받으면 인증할 수 있다")
        void acceptsNewCodeAfterInvalidation() throws Exception {
            requestCode("again@example.com").andExpect(status().isOk());
            for (int attempt = 1; attempt <= 5; attempt++) {
                confirm("again@example.com", "123456");
            }
            clock.advance(Duration.ofSeconds(61));
            requestCode("again@example.com").andExpect(status().isOk());

            confirm("again@example.com", codeOf(lastMail())).andExpect(status().isOk());
        }

        @Test
        @DisplayName("만료된 번호와 발급하지 않은 번호는 410으로 거절한다")
        void rejectsExpiredAndMissingCodes() throws Exception {
            confirm("none@example.com", "123456")
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("AUTH_CODE_EXPIRED"));

            requestCode("slow@example.com").andExpect(status().isOk());
            String code = codeOf(lastMail());
            clock.advance(Duration.ofMinutes(5).plusSeconds(1));

            confirm("slow@example.com", code)
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("AUTH_CODE_EXPIRED"));
        }

        @Test
        @DisplayName("이미 확인한 번호는 다시 쓸 수 없다")
        void rejectsConfirmingTheSameCodeTwice() throws Exception {
            requestCode("twice@example.com").andExpect(status().isOk());
            String code = codeOf(lastMail());
            confirm("twice@example.com", code).andExpect(status().isOk());

            confirm("twice@example.com", code).andExpect(status().isGone());
        }
    }

    @Nested
    @DisplayName("인증번호 재발송")
    class Resend {
        @Test
        @DisplayName("60초 안의 재요청은 거절하고 이후에는 이전 번호를 무효화한다")
        void enforcesIntervalAndInvalidatesPreviousCode() throws Exception {
            requestCode("resend@example.com").andExpect(status().isOk());
            String first = codeOf(lastMail());

            clock.advance(Duration.ofSeconds(59));
            requestCode("resend@example.com")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("AUTH_CODE_RESEND_TOO_SOON"));

            clock.advance(Duration.ofSeconds(1));
            requestCode("resend@example.com").andExpect(status().isOk());
            String second = codeOf(lastMail());

            if (!first.equals(second)) {
                confirm("resend@example.com", first)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("AUTH_CODE_INVALID"));
            }
            confirm("resend@example.com", second).andExpect(status().isOk());
        }

        @Test
        @DisplayName("같은 IP에서 1시간에 20번을 넘게 요청하면 이메일이 달라도 거절한다")
        void limitsCodesPerClientAddress() throws Exception {
            for (int index = 0; index < 20; index++) {
                requestCode("address" + index + "@example.com").andExpect(status().isOk());
            }

            requestCode("address20@example.com")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("AUTH_CODE_SEND_LIMIT_EXCEEDED"));
            assertThat(count("signup_verifications")).isEqualTo(20);
        }

        @Test
        @DisplayName("같은 이메일로 동시에 요청하면 한 건만 발급한다")
        void issuesOnlyOneCodeUnderConcurrentRequests() throws Exception {
            ExecutorService executor = Executors.newFixedThreadPool(4);
            try {
                List<Callable<Integer>> attempts = java.util.stream.IntStream.range(0, 4)
                    .<Callable<Integer>>mapToObj(index -> () -> requestCode("burst@example.com")
                        .andReturn().getResponse().getStatus())
                    .toList();
                List<Integer> statuses = executor.invokeAll(attempts).stream().map(SignUpControllerTest::await).toList();

                assertThat(statuses).containsOnlyOnce(200);
                assertThat(statuses).filteredOn(status -> status != 200).allMatch(status -> status == 429);
                assertThat(count("signup_verifications")).isEqualTo(1);
            } finally {
                executor.shutdownNow();
            }
        }

        @Test
        @DisplayName("한 시간에 다섯 번까지만 보내고 한 시간이 지나면 다시 보낸다")
        void limitsSendsPerHour() throws Exception {
            for (int sent = 1; sent <= 5; sent++) {
                requestCode("limit@example.com").andExpect(status().isOk());
                clock.advance(Duration.ofSeconds(61));
            }

            requestCode("limit@example.com")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("AUTH_CODE_SEND_LIMIT_EXCEEDED"));
            verify(mailSender, Mockito.times(5)).send(any(SimpleMailMessage.class));

            clock.advance(Duration.ofHours(1));
            requestCode("limit@example.com").andExpect(status().isOk());
        }

        @Test
        @DisplayName("메일 발송이 실패하면 502를 돌려주고 바로 다시 요청할 수 있다")
        void discardsCodeWhenDeliveryFails() throws Exception {
            doThrow(new MailSendException("smtp down")).when(mailSender).send(any(SimpleMailMessage.class));

            requestCode("down@example.com")
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("AUTH_EMAIL_DELIVERY_FAILED"));
            assertThat(count("signup_verifications")).isZero();

            Mockito.reset(mailSender);
            requestCode("down@example.com").andExpect(status().isOk());
        }
    }

    @Nested
    @DisplayName("중복 이메일")
    class DuplicateEmail {
        @Test
        @DisplayName("대소문자와 공백이 달라도 가입한 이메일은 인증번호를 보내지 않는다")
        void rejectsRegisteredEmailWhenRequestingCode() throws Exception {
            String token = verifiedToken("dup@example.com");
            signUp("dup@example.com", "처음", PASSWORD, token).andExpect(status().isCreated());
            Mockito.clearInvocations(mailSender);

            requestCode(" DUP@Example.com ")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("AUTH_EMAIL_ALREADY_REGISTERED"));

            verify(mailSender, Mockito.never()).send(any(SimpleMailMessage.class));
        }

        @Test
        @DisplayName("인증 뒤 다른 사람이 먼저 가입했다면 가입을 거절한다")
        void rejectsRegistrationOfEmailTakenAfterVerification() throws Exception {
            String token = verifiedToken("race@example.com");
            jdbc.update("insert into quantpilot.users (id, email, nickname, password_hash, created_at) "
                + "values (gen_random_uuid(), 'race@example.com', 'other', 'x', now())");

            signUp("race@example.com", "늦은사람", PASSWORD, token)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("AUTH_EMAIL_ALREADY_REGISTERED"));

            assertThat(count("users")).isEqualTo(1);
        }

        @Test
        @DisplayName("같은 토큰으로 동시에 가입하면 한 건만 성공한다")
        void registersOnlyOnceUnderConcurrentRequests() throws Exception {
            String token = verifiedToken("parallel@example.com");
            ExecutorService executor = Executors.newFixedThreadPool(4);
            try {
                List<Callable<Integer>> attempts = java.util.stream.IntStream.range(0, 4)
                    .<Callable<Integer>>mapToObj(index -> () -> signUp(
                        "parallel@example.com", "동시" + index + "번", PASSWORD, token)
                        .andReturn().getResponse().getStatus())
                    .toList();
                List<Integer> statuses = executor.invokeAll(attempts).stream().map(SignUpControllerTest::await).toList();

                assertThat(statuses).containsOnlyOnce(201);
                assertThat(statuses).filteredOn(code -> code != 201).allMatch(code -> code == 400 || code == 409);
                assertThat(count("users")).isEqualTo(1);
            } finally {
                executor.shutdownNow();
            }
        }
    }

    @Nested
    @DisplayName("입력 검증")
    class Validation {
        @ParameterizedTest(name = "이메일 ''{0}''")
        @ValueSource(strings = {"x<a@b.co>", "<a@b.co>", "a,b@c.com", "a b@c.com", "a@b", "ü@b.co", "a@b.co;c@d.co"})
        @DisplayName("메일 주소 문법이나 ASCII 밖의 문자를 담은 이메일은 메일을 보내기 전에 거절한다")
        void rejectsEmailsThatAMailParserWouldReadDifferently(String email) throws Exception {
            requestCode(email)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field").value(containsInAnyOrder("email")));
            Mockito.verifyNoInteractions(mailSender);
        }

        @ParameterizedTest(name = "비밀번호 ''{0}''")
        @CsvSource({"short1", "onlyletters", "12345678", "has space only letters"})
        @DisplayName("규칙에 맞지 않는 비밀번호는 password 필드 오류로 거절한다")
        void rejectsWeakPasswords(String password) throws Exception {
            signUp("valid@example.com", "닉네임", password, "token")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REQUEST_INVALID"))
                .andExpect(jsonPath("$.errors[*].field").value(containsInAnyOrder("password")));
        }

        @Test
        @DisplayName("UTF-8로 72바이트를 넘는 비밀번호와 잘못된 닉네임·이메일은 필드별로 알린다")
        void reportsEveryInvalidField() throws Exception {
            String longKorean = "가".repeat(25) + "a1";

            signUp("not-an-email", " a", longKorean, "")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors", hasSize(4)))
                .andExpect(jsonPath("$.errors[*].field")
                    .value(containsInAnyOrder("email", "nickname", "password", "verificationToken")));
        }

        @Test
        @DisplayName("6자리 숫자가 아닌 인증번호는 거절한다")
        void rejectsMalformedCode() throws Exception {
            confirm("valid@example.com", "12ab56")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("code"));
        }

        @Test
        @DisplayName("본문이 없거나 JSON이 아니면 공통 오류로 거절한다")
        void rejectsUnreadableBody() throws Exception {
            mvc.perform(post("/api/auth/signup/verification-codes").contentType(MediaType.APPLICATION_JSON)
                    .content("not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REQUEST_BODY_UNREADABLE"));
        }
    }

    private String verifiedToken(String email) throws Exception {
        requestCode(email).andExpect(status().isOk());
        String body = confirm(email, codeOf(lastMail())).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        JsonNode node = json.readTree(body);
        clock.advance(Duration.ofSeconds(1));
        return node.get("verificationToken").asText();
    }

    private static Void flush(RedisConnection connection) {
        connection.serverCommands().flushAll();
        return null;
    }

    private ResultActions requestCode(String email) throws Exception {
        return mvc.perform(post("/api/auth/signup/verification-codes").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(java.util.Map.of("email", email))));
    }

    private ResultActions confirm(String email, String code) throws Exception {
        return mvc.perform(post("/api/auth/signup/verification-codes/confirm").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(java.util.Map.of("email", email, "code", code))));
    }

    private ResultActions signUp(String email, String nickname, String password, String token) throws Exception {
        return mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(java.util.Map.of(
                "email", email, "nickname", nickname, "password", password, "verificationToken", token))));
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

    private int count(String table) {
        return jdbc.queryForObject("select count(*) from quantpilot." + table, Integer.class);
    }

    private static Integer await(Future<Integer> future) {
        try {
            return future.get();
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    /** A clock the tests move by hand. */
    static class MutableClock extends Clock {
        private volatile Instant now = START;

        void set(Instant instant) {
            now = instant;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
