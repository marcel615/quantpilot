package com.github.marcel615.quantpilot.auth.service;

import com.github.marcel615.quantpilot.auth.repository.UserRepository;
import com.github.marcel615.quantpilot.global.security.AuthenticatedUser;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Confirms that the account of the session still exists before personal data is read or written. The owner of every
 * personal record is the user id of the session, never a value of the request.
 *
 * <p>A write locks the account row like the account changes of {@link AccountService}, so writes of one user run one
 * after another and a withdrawal that waited for a write deletes the finished records with the account, while a write
 * that waited for the withdrawal finds no account instead of writing records of a deleted user.
 */
@Component
@Profile("postgres")
@RequiredArgsConstructor
public class AccountGuard {
    private final UserRepository users;

    /** Locks the account until the surrounding transaction ends. */
    public void lock(AuthenticatedUser principal) {
        users.findByIdForUpdate(principal.id()).orElseThrow(AccountGoneException::new);
    }

    public void require(AuthenticatedUser principal) {
        if (!users.existsById(principal.id())) {
            throw new AccountGoneException();
        }
    }
}
