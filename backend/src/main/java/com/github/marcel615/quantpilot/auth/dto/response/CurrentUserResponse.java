package com.github.marcel615.quantpilot.auth.dto.response;

import java.util.UUID;

import com.github.marcel615.quantpilot.auth.entity.User;

public record CurrentUserResponse(
    UUID id,
    String email,
    String nickname
) {
    public static CurrentUserResponse from(User user) {
        return new CurrentUserResponse(user.getId(), user.getEmail(), user.getNickname());
    }
}
