package com.github.marcel615.quantpilot.auth.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** A browser on one device: it keeps its cookies and sends the CSRF token cookie back as the header. */
public class TestDevice {
    private final MockMvc mvc;
    private final ObjectMapper json;
    private final Map<String, Cookie> cookies = new LinkedHashMap<>();

    public TestDevice(MockMvc mvc, ObjectMapper json) {
        this.mvc = mvc;
        this.json = json;
    }

    public ResultActions login(String email, String password) throws Exception {
        return login(email, password, false);
    }

    public ResultActions login(String email, String password, boolean rememberMe) throws Exception {
        return sendWithToken(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("email", email, "password", password, "rememberMe", rememberMe))));
    }

    public ResultActions me() throws Exception {
        return send(get("/api/auth/me"));
    }

    ResultActions changeNickname(String nickname) throws Exception {
        return sendWithToken(patch("/api/auth/me").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("nickname", nickname))));
    }

    ResultActions changePassword(String currentPassword, String newPassword) throws Exception {
        return sendWithToken(put("/api/auth/me/password").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("currentPassword", currentPassword, "newPassword", newPassword))));
    }

    public ResultActions withdraw(UUID userId, String password) throws Exception {
        return sendWithToken(post("/api/auth/me/withdrawal").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("userId", userId.toString(), "password", password))));
    }

    /** Sends a state-changing request, first fetching a CSRF token like the React client does. */
    public ResultActions sendWithToken(MockHttpServletRequestBuilder request) throws Exception {
        if (!has("XSRF-TOKEN")) {
            send(get("/api/auth/csrf")).andExpect(status().isNoContent());
        }
        return send(request);
    }

    public ResultActions send(MockHttpServletRequestBuilder request) throws Exception {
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

    public Cookie cookie(String name) {
        assertThat(cookies).containsKey(name);
        return cookies.get(name);
    }

    String sessionId() {
        return new String(Base64.getDecoder().decode(cookie("SESSION").getValue()), StandardCharsets.UTF_8);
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
