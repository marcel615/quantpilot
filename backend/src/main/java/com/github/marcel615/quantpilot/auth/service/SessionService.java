package com.github.marcel615.quantpilot.auth.service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.github.marcel615.quantpilot.auth.config.LoginProperties;
import com.github.marcel615.quantpilot.global.security.AuthenticatedUser;
import com.github.marcel615.quantpilot.global.security.RememberMeCookieSerializer;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Profile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.authentication.logout.CompositeLogoutHandler;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfLogoutHandler;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.stereotype.Service;

/**
 * Starts and ends login sessions. Each login is a separate session, so several devices stay signed in at once; the
 * sessions of one user are indexed by the user id for signing out on every device.
 */
@Service
@Profile("postgres")
// Login sessions exist only in the web application, where Spring Session provides the session store.
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class SessionService {
    private final FindByIndexNameSessionRepository<? extends Session> sessions;
    private final SecurityContextRepository securityContextRepository;
    private final LoginProperties properties;
    private final SessionAuthenticationStrategy loginStrategy;
    private final LogoutHandler logoutHandler;
    private final SecurityContextHolderStrategy contextHolder = SecurityContextHolder.getContextHolderStrategy();

    public SessionService(FindByIndexNameSessionRepository<? extends Session> sessions,
        SecurityContextRepository securityContextRepository, CsrfTokenRepository csrfTokenRepository,
        LoginProperties properties) {
        this.sessions = sessions;
        this.securityContextRepository = securityContextRepository;
        this.properties = properties;
        // A new session id defeats session fixation; a new CSRF token stops a token known before the login.
        this.loginStrategy = new CompositeSessionAuthenticationStrategy(List.of(
            new ChangeSessionIdAuthenticationStrategy(), new CsrfAuthenticationStrategy(csrfTokenRepository)));
        this.logoutHandler = new CompositeLogoutHandler(
            new SecurityContextLogoutHandler(), new CsrfLogoutHandler(csrfTokenRepository));
    }

    public void start(AuthenticatedUser user, boolean rememberMe, HttpServletRequest request,
        HttpServletResponse response) {
        Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(
            user, null, AuthorityUtils.createAuthorityList("ROLE_USER"));
        loginStrategy.onAuthentication(authentication, request, response);

        SecurityContext context = contextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        contextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);

        HttpSession session = request.getSession();
        if (rememberMe) {
            session.setMaxInactiveInterval(Math.toIntExact(properties.rememberMeDuration().toSeconds()));
            request.setAttribute(RememberMeCookieSerializer.REMEMBER_ME_ATTRIBUTE, Boolean.TRUE);
        } else {
            session.setMaxInactiveInterval(Math.toIntExact(properties.sessionTimeout().toSeconds()));
        }
        // Write the replacement CSRF cookie in this response so the next request of the client already has it.
        CsrfToken csrfToken = (CsrfToken) request.getAttribute(CsrfToken.class.getName());
        if (csrfToken != null) {
            csrfToken.getToken();
        }
    }

    /** Ends the current session only; the other devices of the user stay signed in. */
    public void endCurrent(HttpServletRequest request, HttpServletResponse response) {
        logoutHandler.logout(request, response, contextHolder.getContext().getAuthentication());
    }

    /** Ends every session of the user, the current one included. */
    public void endAll(AuthenticatedUser user, HttpServletRequest request, HttpServletResponse response) {
        endOthers(user, request);
        endCurrent(request, response);
    }

    /** Ends the sessions of the user on every other device; the session of this request stays. */
    public void endOthers(AuthenticatedUser user, HttpServletRequest request) {
        String currentId = Optional.ofNullable(request.getSession(false)).map(HttpSession::getId).orElse(null);
        // The current session is invalidated through the request so that the session filter does not save it again.
        sessions.findByPrincipalName(user.getName()).keySet().stream()
            .filter(id -> !id.equals(currentId))
            .forEach(sessions::deleteById);
    }

    /**
     * Gives the session of this request a new id and ends the sessions on every other device, after the user proved
     * their identity again by the current password.
     */
    public void rotateAndEndOthers(AuthenticatedUser user, HttpServletRequest request) {
        // The new id exists only in memory until the response is committed, so the others are found by the stored id.
        endOthers(user, request);
        HttpSession session = request.getSession();
        request.changeSessionId();
        // The new id is written as a new cookie; a kept login must keep its cookie lifetime instead of becoming a
        // browser-session cookie that is lost when the browser closes.
        if (session.getMaxInactiveInterval() == properties.rememberMeDuration().toSeconds()) {
            request.setAttribute(RememberMeCookieSerializer.REMEMBER_ME_ATTRIBUTE, Boolean.TRUE);
        }
    }

    /** Ends every session of the user, e.g. after a password reset by someone who is not signed in. */
    public void endEvery(UUID userId) {
        sessions.findByPrincipalName(userId.toString()).keySet().forEach(sessions::deleteById);
    }
}
