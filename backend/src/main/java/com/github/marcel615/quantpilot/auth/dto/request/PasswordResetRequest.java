package com.github.marcel615.quantpilot.auth.dto.request;

import com.github.marcel615.quantpilot.global.validation.MaxUtf8Bytes;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record PasswordResetRequest(
    @NotBlank(message = "이메일을 입력해 주세요.")
    @Size(max = 254, message = "이메일은 254자 이하여야 합니다.")
    @Pattern(regexp = SignUpRequest.EMAIL_PATTERN, message = "이메일 형식을 확인해 주세요.")
    String email,
    @NotBlank(message = "이메일 인증이 필요합니다.")
    @Size(max = 64, message = "이메일 인증 정보가 올바르지 않습니다.")
    String verificationToken,
    @NotBlank(message = "새 비밀번호를 입력해 주세요.")
    @Pattern(regexp = SignUpRequest.PASSWORD_PATTERN, message = "비밀번호는 8~64자이며 영문자와 숫자를 각각 포함해야 합니다.")
    @MaxUtf8Bytes(value = 72, message = "비밀번호가 너무 깁니다. 더 짧게 입력해 주세요.")
    String newPassword
) {
    @Override
    public String toString() {
        return "PasswordResetRequest[email=" + email + ", verificationToken=***, newPassword=***]";
    }
}
