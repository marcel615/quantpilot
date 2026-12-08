package com.github.marcel615.quantpilot.auth.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.marcel615.quantpilot.auth.entity.User;
import com.github.marcel615.quantpilot.auth.repository.UserRepository;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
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
@DisplayName("AccountController")
class AccountControllerTest {
    private static final String EMAIL = "alice@example.com";
    private static final String PASSWORD = "Passw0rd-secret";
    private static final String NEW_PASSWORD = "N3w-password-ok";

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
    private UUID bobId;

    @BeforeEach
    void resetState() {
        jdbc.update("delete from quantpilot.email_verifications");
        jdbc.update("delete from quantpilot.users");
        redisTemplate.execute((RedisCallback<Void>) AccountControllerTest::flush);
        aliceId = users.save(new User(EMAIL, "앨리스", passwordEncoder.encode(PASSWORD), Instant.now())).getId();
        bobId = users.save(new User("bob@example.com", "밥", passwordEncoder.encode(PASSWORD), Instant.now())).getId();
    }

    @Nested
    @DisplayName("닉네임 변경")
    class ChangeNickname {
        @Test
        @DisplayName("세션 사용자의 닉네임만 바꾸고 내 정보와 DB에 반영한다")
        void changesOnlyTheNicknameOfTheSessionUser() throws Exception {
            TestDevice device = signedIn();

            device.changeNickname("새 닉네임")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(aliceId.toString()))
                .andExpect(jsonPath("$.email").value(EMAIL))
                .andExpect(jsonPath("$.nickname").value("새 닉네임"));

            device.me().andExpect(jsonPath("$.nickname").value("새 닉네임"));
            assertThat(nicknameOf(aliceId)).isEqualTo("새 닉네임");
            assertThat(nicknameOf(bobId)).isEqualTo("밥");
        }

        @Test
        @DisplayName("규칙을 어기면 필드별 오류로 거절하고 닉네임을 바꾸지 않는다")
        void rejectsInvalidNicknames() throws Exception {
            TestDevice device = signedIn();

            for (String nickname : new String[] {"a", " 앞공백", "뒤공백 ", "가".repeat(21), ""}) {
                device.changeNickname(nickname)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("REQUEST_INVALID"))
                    .andExpect(jsonPath("$.errors[0].field").value("nickname"));
            }
            assertThat(nicknameOf(aliceId)).isEqualTo("앨리스");
        }

        @Test
        @DisplayName("로그인하지 않으면 401, CSRF 토큰이 없거나 틀리면 403이다")
        void requiresLoginAndCsrfToken() throws Exception {
            TestDevice anonymous = new TestDevice(mvc, json);
            anonymous.changeNickname("몰래").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_REQUIRED"));

            TestDevice device = signedIn();
            mvc.perform(patch("/api/auth/me").contentType(MediaType.APPLICATION_JSON)
                    .cookie(device.cookie("SESSION"))
                    .content(json.writeValueAsString(Map.of("nickname", "토큰없음"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTH_CSRF_INVALID"));
            mvc.perform(patch("/api/auth/me").contentType(MediaType.APPLICATION_JSON)
                    .cookie(device.cookie("SESSION"), device.cookie("XSRF-TOKEN"))
                    .header("X-XSRF-TOKEN", "wrong")
                    .content(json.writeValueAsString(Map.of("nickname", "틀린토큰"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTH_CSRF_INVALID"));
            assertThat(nicknameOf(aliceId)).isEqualTo("앨리스");
        }

        @Test
        @DisplayName("계정이 사라졌으면 세션을 끝내고 401로 응답한다")
        void endsTheSessionOfAMissingAccount() throws Exception {
            TestDevice device = signedIn();
            jdbc.update("delete from quantpilot.users where id = ?", aliceId);

            device.changeNickname("유령").andExpect(status().isUnauthorized());

            device.me().andExpect(status().isUnauthorized());
        }
    }

    @Nested
    @DisplayName("비밀번호 변경")
    class ChangePassword {
        @Test
        @DisplayName("현재 비밀번호가 맞으면 해시를 바꾸고 다른 기기만 로그아웃시킨다")
        void changesPasswordAndEndsOtherSessions(CapturedOutput output) throws Exception {
            TestDevice laptop = signedIn();
            TestDevice phone = signedIn();
            String sessionBefore = laptop.sessionId();

            laptop.changePassword(PASSWORD, NEW_PASSWORD).andExpect(status().isNoContent());

            laptop.me().andExpect(status().isOk()).andExpect(jsonPath("$.email").value(EMAIL));
            assertThat(laptop.sessionId()).isNotEqualTo(sessionBefore);
            assertThat(sessions.findByPrincipalName(aliceId.toString())).containsOnlyKeys(laptop.sessionId());
            phone.me().andExpect(status().isUnauthorized());

            String hash = jdbc.queryForObject("select password_hash from quantpilot.users where id = ?",
                String.class, aliceId);
            assertThat(hash).startsWith("$2").doesNotContain(NEW_PASSWORD);
            assertThat(passwordEncoder.matches(NEW_PASSWORD, hash)).isTrue();
            new TestDevice(mvc, json).login(EMAIL, PASSWORD).andExpect(status().isUnauthorized());
            new TestDevice(mvc, json).login(EMAIL, NEW_PASSWORD).andExpect(status().isOk());
            assertThat(output.getAll()).doesNotContain(PASSWORD).doesNotContain(NEW_PASSWORD);
        }

        @Test
        @DisplayName("로그인 유지 기기는 비밀번호를 바꿔도 쿠키 수명을 유지한다")
        void keepsTheCookieLifetimeOfAKeptLogin() throws Exception {
            TestDevice kept = new TestDevice(mvc, json);
            kept.login(EMAIL, PASSWORD, true).andExpect(status().isOk());
            TestDevice plain = signedIn();

            kept.changePassword(PASSWORD, NEW_PASSWORD).andExpect(status().isNoContent());
            assertThat(kept.cookie("SESSION").getMaxAge()).isEqualTo(14 * 24 * 60 * 60);

            plain.changePassword(NEW_PASSWORD, PASSWORD).andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("다른 사용자의 세션과 비밀번호에는 영향을 주지 않는다")
        void leavesOtherUsersAlone() throws Exception {
            TestDevice bob = new TestDevice(mvc, json);
            bob.login("bob@example.com", PASSWORD).andExpect(status().isOk());
            TestDevice alice = signedIn();

            alice.changePassword(PASSWORD, NEW_PASSWORD).andExpect(status().isNoContent());

            bob.me().andExpect(status().isOk());
            new TestDevice(mvc, json).login("bob@example.com", PASSWORD).andExpect(status().isOk());
        }

        @Test
        @DisplayName("현재 비밀번호가 틀리면 400이며 비밀번호도 다른 기기 세션도 그대로다")
        void rejectsWrongCurrentPassword() throws Exception {
            TestDevice laptop = signedIn();
            TestDevice phone = signedIn();
            String hashBefore = hashOf(aliceId);

            laptop.changePassword("Wrong-pass1", NEW_PASSWORD)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("AUTH_CURRENT_PASSWORD_INVALID"));

            assertThat(hashOf(aliceId)).isEqualTo(hashBefore);
            phone.me().andExpect(status().isOk());
            laptop.me().andExpect(status().isOk());
        }

        @Test
        @DisplayName("새 비밀번호가 현재와 같거나 규칙을 어기면 newPassword 필드 오류로 거절한다")
        void rejectsUnacceptableNewPasswords() throws Exception {
            TestDevice device = signedIn();
            String hashBefore = hashOf(aliceId);

            device.changePassword(PASSWORD, PASSWORD)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REQUEST_INVALID"))
                .andExpect(jsonPath("$.errors[0].field").value("newPassword"));
            for (String weak : new String[] {"short1", "onlyletters", "12345678", "가".repeat(30) + "a1"}) {
                device.changePassword(PASSWORD, weak)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("newPassword"));
            }
            assertThat(hashOf(aliceId)).isEqualTo(hashBefore);
        }

        @Test
        @DisplayName("현재 비밀번호를 5번 틀리면 맞는 비밀번호도 429로 거절한다")
        void limitsWrongCurrentPasswords() throws Exception {
            TestDevice device = signedIn();
            for (int attempt = 0; attempt < 5; attempt++) {
                device.changePassword("Wrong-pass1", NEW_PASSWORD)
                    .andExpect(status().isBadRequest());
            }

            device.changePassword(PASSWORD, NEW_PASSWORD)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("AUTH_PASSWORD_CHANGE_TOO_MANY_ATTEMPTS"));

            assertThat(passwordEncoder.matches(PASSWORD, hashOf(aliceId))).isTrue();
        }

        @Test
        @DisplayName("성공하면 실패 횟수를 지운다")
        void successClearsFailures() throws Exception {
            TestDevice device = signedIn();
            for (int attempt = 0; attempt < 4; attempt++) {
                device.changePassword("Wrong-pass1", NEW_PASSWORD).andExpect(status().isBadRequest());
            }
            device.changePassword(PASSWORD, NEW_PASSWORD).andExpect(status().isNoContent());

            for (int attempt = 0; attempt < 4; attempt++) {
                device.changePassword("Wrong-pass1", "An0ther-pass").andExpect(status().isBadRequest());
            }
            device.changePassword(NEW_PASSWORD, "An0ther-pass").andExpect(status().isNoContent());
        }

        @Test
        @DisplayName("로그인하지 않으면 401, CSRF 토큰이 없으면 403이다")
        void requiresLoginAndCsrfToken() throws Exception {
            new TestDevice(mvc, json).changePassword(PASSWORD, NEW_PASSWORD)
                .andExpect(status().isUnauthorized());

            TestDevice device = signedIn();
            mvc.perform(put("/api/auth/me/password").contentType(MediaType.APPLICATION_JSON)
                    .cookie(device.cookie("SESSION"))
                    .content(json.writeValueAsString(Map.of("currentPassword", PASSWORD, "newPassword", NEW_PASSWORD))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTH_CSRF_INVALID"));
            assertThat(passwordEncoder.matches(PASSWORD, hashOf(aliceId))).isTrue();
        }
    }

    private TestDevice signedIn() throws Exception {
        TestDevice device = new TestDevice(mvc, json);
        device.login(EMAIL, PASSWORD).andExpect(status().isOk());
        return device;
    }

    private String nicknameOf(UUID id) {
        return jdbc.queryForObject("select nickname from quantpilot.users where id = ?", String.class, id);
    }

    private String hashOf(UUID id) {
        return jdbc.queryForObject("select password_hash from quantpilot.users where id = ?", String.class, id);
    }

    private static Void flush(RedisConnection connection) {
        connection.serverCommands().flushAll();
        return null;
    }
}
