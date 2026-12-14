package com.github.marcel615.quantpilot.global.config;

import com.github.marcel615.quantpilot.auth.config.LoginProperties;
import com.github.marcel615.quantpilot.global.security.SecurityErrorWriter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.context.DelegatingSecurityContextRepository;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;

/**
 * Session login for the browser: every API needs a login unless it is listed as public here.
 *
 * <p>State-changing requests carry the CSRF token of the readable {@code XSRF-TOKEN} cookie in the
 * {@code X-XSRF-TOKEN} header. The public POST APIs that neither read nor create a session keep working without it.
 */
@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class SecurityConfig {
    /** Public POST APIs that never use the session, so a forged request gains nothing from the user's cookies. */
    private static final String[] SESSIONLESS_POSTS = {
        "/api/auth/signup/**",
        "/api/auth/password-reset/**",
        "/api/analysis/conditions",
        "/api/analysis/risk",
        "/api/analysis/comparison",
        "/api/analysis/recommendations",
        "/api/analysis/backtest"
    };

    @Bean
    public SecurityFilterChain securityFilterChain(
        HttpSecurity http,
        CsrfTokenRepository csrfTokenRepository,
        SecurityContextRepository securityContextRepository,
        SecurityErrorWriter securityErrorWriter
    ) throws Exception {
        http
            .authorizeHttpRequests(requests -> requests
                .requestMatchers(HttpMethod.GET, "/api/market/**", "/api/dev/analysis-demo", "/api/auth/csrf")
                .permitAll()
                .requestMatchers(HttpMethod.POST, SESSIONLESS_POSTS).permitAll()
                .requestMatchers(HttpMethod.POST, "/api/auth/login", "/api/auth/logout").permitAll()
                .requestMatchers("/error").permitAll()
                .anyRequest().authenticated())
            .csrf(csrf -> csrf
                .csrfTokenRepository(csrfTokenRepository)
                .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler())
                .ignoringRequestMatchers(SESSIONLESS_POSTS))
            .securityContext(context -> context.securityContextRepository(securityContextRepository))
            // An API answers 401 instead of remembering the request for a login page.
            .requestCache(cache -> cache.disable())
            .httpBasic(AbstractHttpConfigurer::disable)
            .formLogin(AbstractHttpConfigurer::disable)
            .logout(logout -> logout
                .logoutUrl("/api/auth/logout")
                .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)))
            .exceptionHandling(exceptions -> exceptions
                .authenticationEntryPoint(securityErrorWriter)
                .accessDeniedHandler(securityErrorWriter));
        return http.build();
    }

    @Bean
    public CsrfTokenRepository csrfTokenRepository(LoginProperties properties) {
        CookieCsrfTokenRepository repository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        repository.setCookieCustomizer(cookie -> cookie.sameSite("Lax").secure(properties.secureCookies()));
        return repository;
    }

    @Bean
    public SecurityContextRepository securityContextRepository() {
        return new DelegatingSecurityContextRepository(
            new RequestAttributeSecurityContextRepository(), new HttpSessionSecurityContextRepository());
    }
}
