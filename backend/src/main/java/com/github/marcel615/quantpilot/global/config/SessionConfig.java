package com.github.marcel615.quantpilot.global.config;

import com.github.marcel615.quantpilot.auth.config.LoginProperties;
import com.github.marcel615.quantpilot.global.security.RememberMeCookieSerializer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.session.web.http.CookieSerializer;

/** The session cookie of the Redis-backed Spring Session, which the {@code postgres} profile uses for logins. */
@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@Profile("postgres")
public class SessionConfig {
    @Bean
    public CookieSerializer cookieSerializer(LoginProperties properties) {
        RememberMeCookieSerializer serializer = new RememberMeCookieSerializer(properties.rememberMeDuration());
        serializer.setCookieName("SESSION");
        serializer.setCookiePath("/");
        serializer.setUseHttpOnlyCookie(true);
        serializer.setSameSite("Lax");
        serializer.setUseSecureCookie(properties.secureCookies());
        return serializer;
    }
}
