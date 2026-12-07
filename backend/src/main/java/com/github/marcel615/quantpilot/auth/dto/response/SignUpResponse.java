package com.github.marcel615.quantpilot.auth.dto.response;

import java.util.UUID;

import com.github.marcel615.quantpilot.auth.entity.User;

public record SignUpResponse(
    UUID id,
    String email,
    String nickname
) {
    public static SignUpResponse from(User user) {
        return new SignUpResponse(user.getId(), user.getEmail(), user.getNickname());
    }
}
