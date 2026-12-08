package com.github.marcel615.quantpilot.global.security;

import java.io.Serial;
import java.io.Serializable;
import java.util.UUID;

import org.springframework.security.core.AuthenticatedPrincipal;

/**
 * The signed-in user kept in the session. Profile data such as the nickname is read from the database instead, so a
 * change shows at once in every session.
 *
 * <p>The principal name is the user id, which also indexes every session of the user for signing out everywhere.
 */
public record AuthenticatedUser(
    UUID id,
    String email
) implements AuthenticatedPrincipal, Serializable {
    @Serial
    private static final long serialVersionUID = 1L;

    @Override
    public String getName() {
        return id.toString();
    }
}
