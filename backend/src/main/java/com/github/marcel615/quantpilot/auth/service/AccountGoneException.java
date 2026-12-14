package com.github.marcel615.quantpilot.auth.service;

import com.github.marcel615.quantpilot.global.exception.BusinessException;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;

/** The account of the session no longer exists, e.g. after a withdrawal on another device. */
public final class AccountGoneException extends BusinessException {
    public AccountGoneException() {
        super(ErrorCode.AUTHENTICATION_REQUIRED);
    }
}
