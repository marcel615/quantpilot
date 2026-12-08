package com.github.marcel615.quantpilot.auth.service;

import java.util.Locale;

/** The email is the unique identifier of an account only in its normalized form. */
final class EmailAddresses {
    private EmailAddresses() {}

    /** Trims surrounding whitespace and lower-cases, the form every stored email and every limit key uses. */
    static String normalize(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }
}
