package com.github.marcel615.quantpilot.auth.entity;

/** What a verification code authorizes. Codes of different purposes never affect each other. */
public enum VerificationPurpose {
    SIGNUP,
    PASSWORD_RESET
}
