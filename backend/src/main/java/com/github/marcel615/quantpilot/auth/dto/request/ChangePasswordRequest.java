package com.github.marcel615.quantpilot.auth.dto.request;

import com.github.marcel615.quantpilot.global.validation.MaxUtf8Bytes;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** The current password proves that the signed-in person knows it, before the new one replaces it. */
public record ChangePasswordRequest(
    @NotBlank(message = "현재 비밀번호를 입력해 주세요.")
    @Size(max = 64, message = "비밀번호는 64자 이하여야 합니다.")
    @MaxUtf8Bytes(value = 72, message = "비밀번호가 너무 깁니다. 더 짧게 입력해 주세요.")
    String currentPassword,
    @NotBlank(message = "새 비밀번호를 입력해 주세요.")
    @Pattern(regexp = SignUpRequest.PASSWORD_PATTERN, message = "비밀번호는 8~64자이며 영문자와 숫자를 각각 포함해야 합니다.")
    @MaxUtf8Bytes(value = 72, message = "비밀번호가 너무 깁니다. 더 짧게 입력해 주세요.")
    String newPassword
) {
    @Override
    public String toString() {
        return "ChangePasswordRequest[currentPassword=***, newPassword=***]";
    }
}
