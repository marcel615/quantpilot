package com.github.marcel615.quantpilot.auth.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.marcel615.quantpilot.auth.controller.SignUpControllerTest.MutableClock;
import com.github.marcel615.quantpilot.auth.entity.User;
import com.github.marcel615.quantpilot.auth.repository.UserRepository;
import com.github.marcel615.quantpilot.auth.service.AttemptLimiter;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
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
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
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
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("회원 탈퇴")
class WithdrawalControllerTest {
    private static final String EMAIL = "alice@example.com";
    private static final String BOB = "bob@example.com";
    private static final String PASSWORD = "Passw0rd-secret";
    private static final String WRONG = "Wrong-pass1";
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
    private DataSource dataSource;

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

    private UUID aliceId;
    private UUID bobId;

    @BeforeEach
    void resetState() {
        jdbc.update("delete from quantpilot.email_verifications");
        jdbc.update("delete from quantpilot.users");
        clock.set(Instant.parse("2026-12-12T00:00:00Z"));
        Mockito.reset(mailSender);
        redisTemplate.execute((RedisCallback<Void>) WithdrawalControllerTest::flush);
        aliceId = users.save(new User(EMAIL, "앨리스", passwordEncoder.encode(PASSWORD), Instant.now())).getId();
        bobId = users.save(new User(BOB, "밥", passwordEncoder.encode(PASSWORD), Instant.now())).getId();
    }

    @Test
    @DisplayName("현재 비밀번호가 맞으면 계정과 인증 기록을 지우고 모든 기기를 로그아웃시킨다")
    void deletesTheAccountAndEndsEverySession(CapturedOutput output) throws Exception {
        TestDevice laptop = signedIn(EMAIL);
        TestDevice phone = signedIn(EMAIL);
        String laptopSession = laptop.sessionId();
        String phoneSession = phone.sessionId();
        resetCode(EMAIL);
        assertThat(verificationsOf(EMAIL)).isOne();

        laptop.withdraw(aliceId, PASSWORD).andExpect(status().isNoContent());

        // Checked before any other request, because a request of a deleted account would end its own session too.
        assertThat(sessions.findByPrincipalName(aliceId.toString())).isEmpty();
        assertThat(sessions.findById(laptopSession)).isNull();
        assertThat(sessions.findById(phoneSession)).isNull();
        assertThat(laptop.has("SESSION")).as("the session cookie is cleared").isFalse();
        assertThat(laptop.has("XSRF-TOKEN")).as("the CSRF cookie is cleared").isFalse();
        laptop.me().andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));
        phone.me().andExpect(status().isUnauthorized());
        assertThat(users.existsById(aliceId)).isFalse();
        assertThat(verificationsOf(EMAIL)).isZero();
        new TestDevice(mvc, json).login(EMAIL, PASSWORD)
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("AUTH_LOGIN_FAILED"));
        assertThat(output.getAll()).doesNotContain(PASSWORD);
    }

    @Test
    @DisplayName("다른 사용자의 계정과 세션은 그대로 둔다")
    void leavesOtherUsersAlone() throws Exception {
        TestDevice bob = signedIn(BOB);
        TestDevice alice = signedIn(EMAIL);

        alice.withdraw(aliceId, PASSWORD).andExpect(status().isNoContent());

        bob.me().andExpect(status().isOk()).andExpect(jsonPath("$.email").value(BOB));
        assertThat(users.existsById(bobId)).isTrue();
        assertThat(sessions.findByPrincipalName(bobId.toString())).containsOnlyKeys(bob.sessionId());
    }

    @Test
    @DisplayName("탈퇴한 이메일은 바로 다시 가입할 수 있고 새 계정은 이전 계정과 무관하다")
    void freesTheEmailForANewSignup() throws Exception {
        TestDevice device = signedIn(EMAIL);
        device.withdraw(aliceId, PASSWORD).andExpect(status().isNoContent());

        signUpCode(EMAIL).andExpect(status().isOk());
        String token = tokenOf(confirmSignUp(EMAIL, codeOf(lastMail())).andExpect(status().isOk()));
        signUp(EMAIL, "새 앨리스", "An0ther-pass", token).andExpect(status().isCreated());

        TestDevice again = new TestDevice(mvc, json);
        again.login(EMAIL, "An0ther-pass").andExpect(status().isOk());
        again.me().andExpect(status().isOk())
            .andExpect(jsonPath("$.nickname").value("새 앨리스"))
            .andExpect(jsonPath("$.id").value(org.hamcrest.Matchers.not(aliceId.toString())));
    }

    @Test
    @DisplayName("탈퇴 전에 받은 비밀번호 재설정 토큰은 탈퇴 뒤에 쓸 수 없다")
    void rejectsAResetTokenIssuedBeforeTheWithdrawal() throws Exception {
        resetCode(EMAIL);
        String token = tokenOf(confirmReset(EMAIL, codeOf(lastMail())).andExpect(status().isOk()));

        signedIn(EMAIL).withdraw(aliceId, PASSWORD).andExpect(status().isNoContent());

        reset(EMAIL, token, "N3w-password-ok")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("AUTH_VERIFICATION_REQUIRED"));
        assertThat(users.findByEmail(EMAIL)).isEmpty();
    }

    @Test
    @DisplayName("로그인 실패 횟수를 지워 같은 이메일의 새 계정이 바로 로그인할 수 있다")
    void clearsTheLoginFailuresOfTheEmail() throws Exception {
        TestDevice device = signedIn(EMAIL);
        for (int attempt = 0; attempt < 4; attempt++) {
            new TestDevice(mvc, json).login(EMAIL, WRONG).andExpect(status().isUnauthorized());
        }

        device.withdraw(aliceId, PASSWORD).andExpect(status().isNoContent());

        assertThat(redisTemplate.hasKey(AttemptLimiter.LOGIN_FAILURES_BY_EMAIL + EMAIL)).isFalse();
    }

    @Test
    @DisplayName("현재 비밀번호가 틀리면 400이며 계정과 세션을 그대로 둔다")
    void rejectsAWrongPassword() throws Exception {
        TestDevice laptop = signedIn(EMAIL);
        TestDevice phone = signedIn(EMAIL);

        laptop.withdraw(aliceId, WRONG)
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("AUTH_CURRENT_PASSWORD_INVALID"));

        assertThat(users.existsById(aliceId)).isTrue();
        laptop.me().andExpect(status().isOk());
        phone.me().andExpect(status().isOk());
    }

    @Test
    @DisplayName("빈 비밀번호는 password 필드 오류로 거절한다")
    void rejectsABlankPassword() throws Exception {
        TestDevice device = signedIn(EMAIL);

        device.withdraw(aliceId, "")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("REQUEST_INVALID"))
            .andExpect(jsonPath("$.errors[0].field").value("password"));
        assertThat(users.existsById(aliceId)).isTrue();
    }

    @Test
    @DisplayName("화면에서 확인한 계정과 세션의 계정이 다르면 409로 거절하고 아무것도 세거나 지우지 않는다")
    void rejectsAnotherAccountThanTheSession() throws Exception {
        TestDevice device = signedIn(EMAIL);

        device.withdraw(bobId, PASSWORD)
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("AUTH_ACCOUNT_MISMATCH"));

        assertThat(users.existsById(aliceId)).isTrue();
        assertThat(users.existsById(bobId)).isTrue();
        assertThat(redisTemplate.hasKey(AttemptLimiter.CURRENT_PASSWORD_FAILURES_BY_USER + aliceId)).isFalse();
        device.me().andExpect(status().isOk()).andExpect(jsonPath("$.email").value(EMAIL));
    }

    @Test
    @DisplayName("계정 ID가 없으면 userId 필드 오류로 거절한다")
    void requiresTheUserId() throws Exception {
        TestDevice device = signedIn(EMAIL);

        device.sendWithToken(post("/api/auth/me/withdrawal").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("password", PASSWORD))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("REQUEST_INVALID"))
            .andExpect(jsonPath("$.errors[0].field").value("userId"));
        assertThat(users.existsById(aliceId)).isTrue();
    }

    @Test
    @DisplayName("비밀번호 변경과 탈퇴의 현재 비밀번호 실패를 함께 세어 5번 뒤에는 맞아도 429다")
    void sharesTheLimitWithThePasswordChange() throws Exception {
        TestDevice device = signedIn(EMAIL);
        for (int attempt = 0; attempt < 3; attempt++) {
            device.changePassword(WRONG, "N3w-password-ok").andExpect(status().isBadRequest());
        }
        for (int attempt = 0; attempt < 2; attempt++) {
            device.withdraw(aliceId, WRONG).andExpect(status().isBadRequest());
        }

        device.withdraw(aliceId, PASSWORD)
            .andExpect(status().isTooManyRequests())
            .andExpect(jsonPath("$.code").value("AUTH_WITHDRAWAL_TOO_MANY_ATTEMPTS"));
        device.changePassword(PASSWORD, "N3w-password-ok")
            .andExpect(status().isTooManyRequests())
            .andExpect(jsonPath("$.code").value("AUTH_PASSWORD_CHANGE_TOO_MANY_ATTEMPTS"));
        assertThat(users.existsById(aliceId)).isTrue();
    }

    @Test
    @DisplayName("로그인하지 않으면 401, CSRF 토큰이 없으면 403이며 아무것도 지우지 않는다")
    void requiresLoginAndCsrfToken() throws Exception {
        new TestDevice(mvc, json).withdraw(aliceId, PASSWORD)
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));

        TestDevice device = signedIn(EMAIL);
        mvc.perform(post("/api/auth/me/withdrawal").contentType(MediaType.APPLICATION_JSON)
                .cookie(device.cookie("SESSION"))
                .content(json.writeValueAsString(Map.of("userId", aliceId.toString(), "password", PASSWORD))))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("AUTH_CSRF_INVALID"));
        assertThat(users.existsById(aliceId)).isTrue();
        device.me().andExpect(status().isOk());
    }

    @Test
    @DisplayName("다른 기기에서 이미 탈퇴했으면 이 세션을 끝내고 401로 응답한다")
    void endsTheSessionWhenTheAccountIsAlreadyGone() throws Exception {
        TestDevice laptop = signedIn(EMAIL);
        TestDevice stale = signedIn(EMAIL);
        jdbc.update("delete from quantpilot.users where id = ?", aliceId);

        stale.withdraw(aliceId, PASSWORD).andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));

        assertThat(stale.has("SESSION")).isFalse();
        assertThat(sessions.findByPrincipalName(aliceId.toString())).containsOnlyKeys(laptop.sessionId());
    }

    @Test
    @DisplayName("두 기기에서 동시에 탈퇴해도 한 번만 지우고 다른 요청은 401로 끝난다")
    void deletesOnceWhenTwoDevicesWithdrawAtOnce() throws Exception {
        TestDevice laptop = signedIn(EMAIL);
        TestDevice phone = signedIn(EMAIL);
        // Each device has its CSRF token before the race, so both requests reach the withdrawal at once.
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> first = pool.submit(statusAfter(start, laptop));
            Future<Integer> second = pool.submit(statusAfter(start, phone));
            start.countDown();

            assertThat(new int[] {first.get(), second.get()}).containsExactlyInAnyOrder(204, 401);
        } finally {
            pool.shutdownNow();
        }
        assertThat(users.existsById(aliceId)).isFalse();
        assertThat(sessions.findByPrincipalName(aliceId.toString())).isEmpty();
    }

    @Test
    @DisplayName("진행 중인 비밀번호 재설정이 끝나기를 기다린 뒤 새 비밀번호로 확인하므로 이전 비밀번호로는 탈퇴할 수 없다")
    void checksThePasswordOfAResetThatWasRunning() throws Exception {
        TestDevice device = signedIn(EMAIL);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (Connection reset = dataSource.getConnection()) {
            try {
                // Stands for a password reset of the email that holds its lock while it saves the new password.
                holdResetLock(reset, EMAIL);
                Future<MvcResult> withdrawal = pool.submit(() -> device.withdraw(aliceId, PASSWORD).andReturn());
                awaitAdvisoryLockWaiter();
                execute(reset, "update quantpilot.users set password_hash = ? where id = ?",
                    passwordEncoder.encode("N3w-password-ok"), aliceId);
                releaseLocks(reset);

                MvcResult result = withdrawal.get(30, TimeUnit.SECONDS);
                assertThat(result.getResponse().getStatus()).isEqualTo(400);
                assertThat(result.getResponse().getContentAsString()).contains("AUTH_CURRENT_PASSWORD_INVALID");
            } finally {
                // Released before the connection goes back to the pool, also after a failure.
                releaseLocks(reset);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(users.existsById(aliceId)).isTrue();
    }

    @Test
    @DisplayName("늦게 끝난 중복 탈퇴는 그 사이 같은 이메일로 받은 가입 인증 기록을 지우지 않는다")
    void aLateWithdrawalKeepsTheRecordsOfANewSignup() throws Exception {
        TestDevice phone = signedIn(EMAIL);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (Connection first = dataSource.getConnection()) {
            try {
                // Stands for a first withdrawal that holds the lock: it deletes the account and the email signs up again
                // before the late request of another device goes on.
                holdResetLock(first, EMAIL);
                Future<MvcResult> late = pool.submit(() -> phone.withdraw(aliceId, PASSWORD).andReturn());
                awaitAdvisoryLockWaiter();
                execute(first, "delete from quantpilot.users where id = ?", aliceId);
                signUpCode(EMAIL).andExpect(status().isOk());
                releaseLocks(first);

                assertThat(late.get(30, TimeUnit.SECONDS).getResponse().getStatus()).isEqualTo(401);
            } finally {
                // Released before the connection goes back to the pool, also after a failure.
                releaseLocks(first);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(verificationsOf(EMAIL)).isOne();
    }

    /**
     * Holds the password reset lock of the email on this connection, like a reset or a first withdrawal does. A
     * session-level lock conflicts with the transaction-level lock of the same key that the application takes. The
     * competing writes of a test run on the same connection, so an implementation that locked the row before the
     * reset lock deadlocks in the database, which ends it, instead of hanging the test; the lock timeout bounds any
     * other wait.
     */
    private static void holdResetLock(Connection connection, String email) throws Exception {
        execute(connection, "set lock_timeout = '10s'");
        execute(connection, "select pg_advisory_lock(hashtext('PASSWORD_RESET' || ':' || ?))", email);
    }

    /** Releases the session-level locks before the connection goes back to the pool, also after a failure. */
    private static void releaseLocks(Connection connection) throws Exception {
        execute(connection, "select pg_advisory_unlock_all()");
        execute(connection, "reset lock_timeout");
    }

    private static void execute(Connection connection, String sql, Object... arguments) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int index = 0; index < arguments.length; index++) {
                statement.setObject(index + 1, arguments[index]);
            }
            statement.execute();
        }
    }

    private void awaitAdvisoryLockWaiter() throws InterruptedException {
        for (int attempt = 0; attempt < 200; attempt++) {
            Integer waiting = jdbc.queryForObject(
                "select count(*) from pg_stat_activity where wait_event_type = 'Lock' and wait_event = 'advisory'",
                Integer.class);
            if (waiting != null && waiting > 0) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("the withdrawal did not wait for the password reset lock");
    }

    private Callable<Integer> statusAfter(CountDownLatch start, TestDevice device) {
        return () -> {
            start.await();
            return device.withdraw(aliceId, PASSWORD).andReturn().getResponse().getStatus();
        };
    }

    private TestDevice signedIn(String email) throws Exception {
        TestDevice device = new TestDevice(mvc, json);
        device.login(email, PASSWORD).andExpect(status().isOk());
        return device;
    }

    private void resetCode(String email) throws Exception {
        mvc.perform(post("/api/auth/password-reset/verification-codes").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email))))
            .andExpect(status().isOk());
        // Several codes of one test would otherwise hit the resend interval.
        clock.advance(Duration.ofSeconds(61));
    }

    private ResultActions confirmReset(String email, String code) throws Exception {
        return mvc.perform(post("/api/auth/password-reset/verification-codes/confirm")
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("email", email, "code", code))));
    }

    private ResultActions reset(String email, String token, String newPassword) throws Exception {
        return mvc.perform(post("/api/auth/password-reset").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of(
                "email", email, "verificationToken", token, "newPassword", newPassword))));
    }

    private ResultActions signUpCode(String email) throws Exception {
        return mvc.perform(post("/api/auth/signup/verification-codes").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("email", email))));
    }

    private ResultActions confirmSignUp(String email, String code) throws Exception {
        return mvc.perform(post("/api/auth/signup/verification-codes/confirm").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("email", email, "code", code))));
    }

    private ResultActions signUp(String email, String nickname, String password, String token) throws Exception {
        return mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of(
                "email", email, "nickname", nickname, "password", password, "verificationToken", token))));
    }

    private String tokenOf(ResultActions confirmed) throws Exception {
        return json.readTree(confirmed.andReturn().getResponse().getContentAsString()).get("verificationToken").asText();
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

    private int verificationsOf(String email) {
        return jdbc.queryForObject("select count(*) from quantpilot.email_verifications where email = ?",
            Integer.class, email);
    }

    private static Void flush(RedisConnection connection) {
        connection.serverCommands().flushAll();
        return null;
    }
}
