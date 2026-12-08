package com.github.marcel615.quantpilot.auth.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record UpdateNicknameRequest(
    @NotBlank(message = "닉네임을 입력해 주세요.")
    @Pattern(regexp = SignUpRequest.NICKNAME_PATTERN, message = "닉네임은 앞뒤 공백 없이 2~20자여야 합니다.")
    String nickname
) {}
