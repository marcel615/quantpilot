package com.github.marcel615.quantpilot.global.config;

import com.github.marcel615.quantpilot.global.exception.BusinessException;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;
import com.github.marcel615.quantpilot.global.security.AuthenticatedUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Refuses a request of personal data that a screen sent for one account while the session belongs to another.
 *
 * <p>A browser shares its session cookie between tabs, so a tab that still shows account A sends B's session after
 * another tab signed in as B. The screen names the account it shows in {@code X-QuantPilot-Account}; a different
 * session account is answered with 409 and nothing is read or written. Clients that do not send the header are not
 * affected, since the session still decides whose data it is.
 */
public class AccountHeaderInterceptor implements HandlerInterceptor {
    public static final String HEADER = "X-QuantPilot-Account";

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String shown = request.getHeader(HEADER);
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (shown != null && authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser user
            && !user.id().toString().equalsIgnoreCase(shown.trim())) {
            throw new BusinessException(ErrorCode.ACCOUNT_CHANGED);
        }
        return true;
    }
}
