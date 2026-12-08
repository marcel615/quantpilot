package com.github.marcel615.quantpilot.global.security;

import java.time.Duration;

import org.springframework.session.web.http.DefaultCookieSerializer;

/**
 * Writes the session cookie as a browser-session cookie, or with a fixed lifetime when the login asked to stay signed
 * in. The cookie is written only when the session id changes, so a kept login ends at the latest one lifetime after the
 * login even while the server keeps extending an active session.
 */
public class RememberMeCookieSerializer extends DefaultCookieSerializer {
    /** Request attribute that the login sets to keep the session cookie after the browser closes. */
    public static final String REMEMBER_ME_ATTRIBUTE = RememberMeCookieSerializer.class.getName() + ".REMEMBER_ME";

    private final int rememberMeSeconds;

    public RememberMeCookieSerializer(Duration rememberMeDuration) {
        this.rememberMeSeconds = Math.toIntExact(rememberMeDuration.toSeconds());
    }

    @Override
    public void writeCookieValue(CookieValue cookieValue) {
        boolean rememberMe = cookieValue.getRequest().getAttribute(REMEMBER_ME_ATTRIBUTE) != null;
        if (rememberMe && !cookieValue.getCookieValue().isEmpty()) {
            cookieValue.setCookieMaxAge(rememberMeSeconds);
        }
        super.writeCookieValue(cookieValue);
    }
}
