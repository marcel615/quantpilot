package com.github.marcel615.quantpilot.auth.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.marcel615.quantpilot.auth.entity.User;
import com.github.marcel615.quantpilot.auth.repository.UserRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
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
@DisplayName("SessionController")
class SessionControllerTest {
    private static final String EMAIL = "alice@example.com";
    private static final String PASSWORD = "Passw0rd-secret";

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17")
        .withUsername("quantpilot");

    @Container
    @ServiceConnection(name = "redis")
    static final GenericContainer<?> redis = new GenericContainer<>("redis:7.4-alpine").withExposedPorts(6379);

    @Autowired
    private MockMvc mvc;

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

    private UUID aliceId;

    @BeforeEach
    void resetState() {
        jdbc.update("delete from quantpilot.signup_verifications");
        jdbc.update("delete from quantpilot.users");
        redisTemplate.execute((RedisCallback<Void>) SessionControllerTest::flush);
        aliceId = users.save(new User(EMAIL, "앨리스", passwordEncoder.encode(PASSWORD), Instant.now())).getId();
    }

    @Nested
    @DisplayName("로그인")
    class Login {
        @Test
        @DisplayName("가입한 계정으로 로그인하면 HttpOnly·SameSite=Lax 브라우저 세션 쿠키를 받고 내 정보를 조회한다")
        void startsBrowserSessionAndReturnsCurrentUser() throws Exception {
            Device device = new Device();

            device.login(" Alice@Example.com ", PASSWORD, false)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(aliceId.toString()))
                .andExpect(jsonPath("$.email").value(EMAIL))
                .andExpect(jsonPath("$.nickname").value("앨리스"))
                .andExpect(jsonPath("$.password").doesNotExist());

            Cookie cookie = device.cookie("SESSION");
            assertThat(cookie.isHttpOnly()).isTrue();
            assertThat(cookie.getAttribute("SameSite")).isEqualTo("Lax");
            assertThat(cookie.getPath()).isEqualTo("/");
            assertThat(cookie.getMaxAge()).isEqualTo(-1);
            assertThat(device.session().getMaxInactiveInterval()).isEqualTo(Duration.ofMinutes(30));
            device.me().andExpect(status().isOk()).andExpect(jsonPath("$.nickname").value("앨리스"));
        }

        @Test
        @DisplayName("로그인 유지를 선택하면 세션 쿠키와 서버 세션이 14일 동안 유지된다")
        void keepsLoginForFourteenDays() throws Exception {
            Device device = new Device();

            device.login(EMAIL, PASSWORD, true).andExpect(status().isOk());

            assertThat(device.cookie("SESSION").getMaxAge()).isEqualTo((int) Duration.ofDays(14).toSeconds());
            assertThat(device.session().getMaxInactiveInterval()).isEqualTo(Duration.ofDays(14));
        }

        @Test
        @DisplayName("틀린 비밀번호와 없는 이메일은 같은 401로 거절하고 세션을 만들지 않으며 비밀번호를 기록하지 않는다")
        void rejectsWrongPasswordAndUnknownEmailAlike(CapturedOutput output) throws Exception {
            Device device = new Device();

            String wrongPassword = device.login(EMAIL, "Wrong-passw0rd", false)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_LOGIN_FAILED"))
                .andReturn().getResponse().getContentAsString();
            String unknownEmail = device.login("nobody@example.com", "Wrong-passw0rd", false)
                .andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();

            assertThat(unknownEmail).isEqualTo(wrongPassword);
            assertThat(device.has("SESSION")).isFalse();
            assertThat(output).doesNotContain("Wrong-passw0rd").doesNotContain(PASSWORD);
        }

        @Test
        @DisplayName("다시 로그인하면 세션 ID가 바뀌고 이전 세션 ID는 쓸 수 없다")
        void replacesSessionIdOnLogin() throws Exception {
            Device device = new Device();
            device.login(EMAIL, PASSWORD, false).andExpect(status().isOk());
            Cookie before = device.cookie("SESSION");

            device.login(EMAIL, PASSWORD, false).andExpect(status().isOk());

            assertThat(device.cookie("SESSION").getValue()).isNotEqualTo(before.getValue());
            Device stolen = new Device();
            stolen.cookies.put("SESSION", before);
            stolen.me().andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("입력 형식이 맞지 않으면 필드별 오류를 반환한다")
        void rejectsInvalidInput() throws Exception {
            new Device().login("", "", false)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REQUEST_INVALID"))
                .andExpect(jsonPath("$.errors[*].field").value(org.hamcrest.Matchers.hasItems("email", "password")));
        }
    }

    @Nested
    @DisplayName("CSRF")
    class Csrf {
        @Test
        @DisplayName("CSRF 토큰이 없거나 틀린 로그인을 403으로 거절한다")
        void rejectsLoginWithoutValidToken() throws Exception {
            mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(loginBody(EMAIL,
                    PASSWORD, false)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTH_CSRF_INVALID"));

            Device device = new Device();
            device.issueCsrfToken();
            mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                    .cookie(device.cookie("XSRF-TOKEN"))
                    .header("X-XSRF-TOKEN", "forged")
                    .content(loginBody(EMAIL, PASSWORD, false)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTH_CSRF_INVALID"));
        }

        @Test
        @DisplayName("CSRF 토큰 없는 로그아웃을 거절하고 세션을 유지한다")
        void keepsSessionWhenLogoutHasNoToken() throws Exception {
            Device device = new Device();
            device.login(EMAIL, PASSWORD, false).andExpect(status().isOk());

            mvc.perform(post("/api/auth/logout").cookie(device.cookie("SESSION")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTH_CSRF_INVALID"));

            device.me().andExpect(status().isOk());
        }

        @Test
        @DisplayName("CSRF 토큰 쿠키는 스크립트가 읽을 수 있고 로그인할 때 새 토큰으로 바뀐다")
        void rotatesReadableTokenOnLogin() throws Exception {
            Device device = new Device();
            device.issueCsrfToken();
            Cookie before = device.cookie("XSRF-TOKEN");
            assertThat(before.isHttpOnly()).isFalse();
            assertThat(before.getAttribute("SameSite")).isEqualTo("Lax");

            device.login(EMAIL, PASSWORD, false).andExpect(status().isOk());

            assertThat(device.cookie("XSRF-TOKEN").getValue()).isNotEqualTo(before.getValue());
            device.logout().andExpect(status().isNoContent());
        }
    }

    @Nested
    @DisplayName("여러 기기와 로그아웃")
    class Devices {
        @Test
        @DisplayName("한 기기의 로그아웃은 다른 기기의 세션을 유지한다")
        void logoutEndsOnlyCurrentDevice() throws Exception {
            Device laptop = new Device();
            Device phone = new Device();
            laptop.login(EMAIL, PASSWORD, false).andExpect(status().isOk());
            phone.login(EMAIL, PASSWORD, true).andExpect(status().isOk());

            laptop.logout().andExpect(status().isNoContent());

            assertThat(laptop.has("SESSION")).isFalse();
            laptop.me().andExpect(status().isUnauthorized());
            phone.me().andExpect(status().isOk());
            assertThat(sessions.findByPrincipalName(aliceId.toString())).hasSize(1);
        }

        @Test
        @DisplayName("모든 기기 로그아웃은 현재 기기를 포함한 모든 세션을 끝낸다")
        void logoutAllEndsEverySession() throws Exception {
            Device laptop = new Device();
            Device phone = new Device();
            laptop.login(EMAIL, PASSWORD, false).andExpect(status().isOk());
            phone.login(EMAIL, PASSWORD, true).andExpect(status().isOk());
            Cookie phoneSession = phone.cookie("SESSION");

            phone.sendWithToken(post("/api/auth/logout-all")).andExpect(status().isNoContent());

            laptop.me().andExpect(status().isUnauthorized());
            Device stale = new Device();
            stale.cookies.put("SESSION", phoneSession);
            stale.me().andExpect(status().isUnauthorized());
            assertThat(sessions.findByPrincipalName(aliceId.toString())).isEmpty();
        }

        @Test
        @DisplayName("CSRF 토큰 없는 모든 기기 로그아웃은 403으로 거절하고 세션을 유지한다")
        void rejectsLogoutAllWithoutToken() throws Exception {
            Device laptop = new Device();
            laptop.login(EMAIL, PASSWORD, false).andExpect(status().isOk());
            laptop.cookies.remove("XSRF-TOKEN");

            laptop.send(post("/api/auth/logout-all"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTH_CSRF_INVALID"));

            laptop.me().andExpect(status().isOk());
        }

        @Test
        @DisplayName("유휴 시간이 지난 세션은 401로 처리한다")
        void rejectsExpiredSession() throws Exception {
            Device device = new Device();
            device.login(EMAIL, PASSWORD, false).andExpect(status().isOk());

            expire(device.sessionId());

            device.me()
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));
        }

        @Test
        @DisplayName("계정이 없어지면 남은 세션을 끝내고 401로 처리한다")
        void endsSessionOfRemovedUser() throws Exception {
            Device device = new Device();
            device.login(EMAIL, PASSWORD, false).andExpect(status().isOk());

            String sessionId = device.sessionId();
            jdbc.update("delete from quantpilot.users");

            device.me().andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));
            assertThat(device.has("SESSION")).isFalse();
            assertThat(sessions.findById(sessionId)).isNull();
        }
    }

    @Nested
    @DisplayName("접근 제어")
    class AccessRules {
        @Test
        @DisplayName("비로그인 사용자는 보호 API와 없는 경로에서 401을 받는다")
        void requiresLoginOutsidePublicApis() throws Exception {
            Device anonymous = new Device();
            anonymous.me().andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));
            anonymous.sendWithToken(post("/api/auth/logout-all"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));
            mvc.perform(get("/api/portfolios"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));
        }

        @Test
        @DisplayName("각 세션의 내 정보는 그 세션의 사용자만 반환한다")
        void returnsOnlyTheSessionOwner() throws Exception {
            users.save(new User("bob@example.com", "밥", passwordEncoder.encode(PASSWORD), Instant.now()));
            Device alice = new Device();
            Device bob = new Device();
            alice.login(EMAIL, PASSWORD, false).andExpect(status().isOk());
            bob.login("bob@example.com", PASSWORD, false).andExpect(status().isOk());

            alice.me().andExpect(jsonPath("$.email").value(EMAIL));
            bob.me().andExpect(jsonPath("$.email").value("bob@example.com"));
        }

        @Test
        @DisplayName("로그아웃은 로그인하지 않아도 204로 응답한다")
        void allowsLogoutWithoutSession() throws Exception {
            new Device().logout().andExpect(status().isNoContent());
        }
    }

    @Nested
    @DisplayName("로그인 실패 제한")
    class FailureLimits {
        @Test
        @DisplayName("같은 이메일로 5번 실패하면 맞는 비밀번호도 429로 거절한다")
        void locksEmailAfterFiveFailures() throws Exception {
            Device device = new Device();
            for (int attempt = 0; attempt < 5; attempt++) {
                device.login(EMAIL, "Wrong-passw0rd", false).andExpect(status().isUnauthorized());
            }

            device.login(EMAIL, PASSWORD, false)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("AUTH_LOGIN_TOO_MANY_ATTEMPTS"));
            assertThat(redisTemplate.getExpire("quantpilot:auth:login-failures:email:" + EMAIL))
                .isPositive()
                .isLessThanOrEqualTo(Duration.ofMinutes(15).toSeconds());
        }

        @Test
        @DisplayName("로그인에 성공하면 이메일의 실패 횟수를 초기화한다")
        void resetsEmailFailuresOnSuccess() throws Exception {
            Device device = new Device();
            for (int attempt = 0; attempt < 4; attempt++) {
                device.login(EMAIL, "Wrong-passw0rd", false).andExpect(status().isUnauthorized());
            }
            device.login(EMAIL, PASSWORD, false).andExpect(status().isOk());

            for (int attempt = 0; attempt < 4; attempt++) {
                device.login(EMAIL, "Wrong-passw0rd", false).andExpect(status().isUnauthorized());
            }
            device.login(EMAIL, PASSWORD, false).andExpect(status().isOk());
        }

        @Test
        @DisplayName("동시에 틀린 비밀번호를 보내도 비밀번호 확인은 5번까지만 한다")
        void limitsConcurrentFailures() throws Exception {
            List<Device> devices = IntStream.range(0, 20).mapToObj(index -> new Device()).toList();
            for (Device device : devices) {
                device.issueCsrfToken();
            }
            ExecutorService executor = Executors.newFixedThreadPool(10);
            try {
                List<Callable<Integer>> attempts = devices.stream()
                    .<Callable<Integer>>map(device -> () -> device.login(EMAIL, "Wrong-passw0rd", false)
                        .andReturn().getResponse().getStatus())
                    .toList();
                List<Integer> statuses = executor.invokeAll(attempts).stream().map(SessionControllerTest::await).toList();

                assertThat(statuses).filteredOn(status -> status == 401).hasSize(5);
                assertThat(statuses).filteredOn(status -> status == 429).hasSize(15);
            } finally {
                executor.shutdownNow();
            }
        }

        @Test
        @DisplayName("성공한 로그인은 IP의 실패 횟수에 세지 않는다")
        void doesNotCountSuccessForClientAddress() throws Exception {
            Device device = new Device();
            for (int attempt = 0; attempt < 29; attempt++) {
                device.login("guess" + attempt + "@example.com", "Wrong-passw0rd", false)
                    .andExpect(status().isUnauthorized());
            }
            for (int attempt = 0; attempt < 3; attempt++) {
                device.login(EMAIL, PASSWORD, false).andExpect(status().isOk());
            }

            device.login("guess-last@example.com", "Wrong-passw0rd", false).andExpect(status().isUnauthorized());
            device.login(EMAIL, PASSWORD, false).andExpect(status().isTooManyRequests());
        }

        @Test
        @DisplayName("같은 IP에서 30번 실패하면 다른 이메일도 429로 거절한다")
        void locksClientAddressAfterThirtyFailures() throws Exception {
            Device device = new Device();
            for (int attempt = 0; attempt < 30; attempt++) {
                device.login("guess" + attempt + "@example.com", "Wrong-passw0rd", false)
                    .andExpect(status().isUnauthorized());
            }

            device.login(EMAIL, PASSWORD, false)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("AUTH_LOGIN_TOO_MANY_ATTEMPTS"));
        }
    }

    private static Integer await(Future<Integer> status) {
        try {
            return status.get();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        } catch (ExecutionException exception) {
            throw new IllegalStateException(exception.getCause());
        }
    }

    private void expire(String sessionId) {
        Session session = sessions.findById(sessionId);
        session.setLastAccessedTime(Instant.now().minus(Duration.ofMinutes(31)));
        save(session);
    }

    @SuppressWarnings("unchecked")
    private <S extends Session> void save(S session) {
        ((FindByIndexNameSessionRepository<S>) sessions).save(session);
    }

    private String loginBody(String email, String password, boolean rememberMe) throws Exception {
        return json.writeValueAsString(Map.of("email", email, "password", password, "rememberMe", rememberMe));
    }

    private static Void flush(RedisConnection connection) {
        connection.serverCommands().flushAll();
        return null;
    }

    /** A browser on one device: it keeps its cookies and sends the CSRF token cookie back as the header. */
    private class Device {
        private final Map<String, Cookie> cookies = new LinkedHashMap<>();

        ResultActions login(String email, String password, boolean rememberMe) throws Exception {
            return sendWithToken(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(loginBody(email, password, rememberMe)));
        }

        ResultActions logout() throws Exception {
            return sendWithToken(post("/api/auth/logout"));
        }

        ResultActions me() throws Exception {
            return send(get("/api/auth/me"));
        }

        void issueCsrfToken() throws Exception {
            send(get("/api/auth/csrf")).andExpect(status().isNoContent());
        }

        /** Sends a state-changing request, first fetching a CSRF token like the React client does. */
        ResultActions sendWithToken(MockHttpServletRequestBuilder request) throws Exception {
            if (!has("XSRF-TOKEN")) {
                issueCsrfToken();
            }
            return send(request);
        }

        ResultActions send(MockHttpServletRequestBuilder request) throws Exception {
            if (has("XSRF-TOKEN")) {
                request.header("X-XSRF-TOKEN", cookie("XSRF-TOKEN").getValue());
            }
            if (!cookies.isEmpty()) {
                request.cookie(cookies.values().toArray(Cookie[]::new));
            }
            ResultActions result = mvc.perform(request);
            keep(result.andReturn().getResponse());
            return result;
        }

        boolean has(String name) {
            return cookies.containsKey(name);
        }

        Cookie cookie(String name) {
            assertThat(cookies).containsKey(name);
            return cookies.get(name);
        }

        String sessionId() {
            return new String(Base64.getDecoder().decode(cookie("SESSION").getValue()), StandardCharsets.UTF_8);
        }

        Session session() {
            return sessions.findById(sessionId());
        }

        private void keep(MockHttpServletResponse response) {
            for (Cookie cookie : response.getCookies()) {
                if (cookie.getMaxAge() == 0 || cookie.getValue().isEmpty()) {
                    cookies.remove(cookie.getName());
                } else {
                    cookies.put(cookie.getName(), cookie);
                }
            }
        }
    }
}
