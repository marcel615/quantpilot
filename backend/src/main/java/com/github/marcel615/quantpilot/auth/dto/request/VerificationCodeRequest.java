package com.github.marcel615.quantpilot.auth.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record VerificationCodeRequest(
    @NotBlank(message = "이메일을 입력해 주세요.")
    @Size(max = 254, message = "이메일은 254자 이하여야 합니다.")
    @Pattern(regexp = SignUpRequest.EMAIL_PATTERN, message = "이메일 형식을 확인해 주세요.")
    String email
) {}
