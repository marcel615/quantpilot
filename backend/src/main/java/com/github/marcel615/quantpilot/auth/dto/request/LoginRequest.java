package com.github.marcel615.quantpilot.auth.dto.request;

import com.github.marcel615.quantpilot.global.validation.MaxUtf8Bytes;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** {@code rememberMe} keeps the login after the browser closes; it is false when left out. */
public record LoginRequest(
    @NotBlank(message = "이메일을 입력해 주세요.")
    @Size(max = 254, message = "이메일은 254자 이하여야 합니다.")
    String email,
    @NotBlank(message = "비밀번호를 입력해 주세요.")
    @Size(max = 64, message = "비밀번호는 64자 이하여야 합니다.")
    @MaxUtf8Bytes(value = 72, message = "비밀번호가 너무 깁니다. 더 짧게 입력해 주세요.")
    String password,
    boolean rememberMe
) {
    @Override
    public String toString() {
        return "LoginRequest[email=" + email + ", password=***, rememberMe=" + rememberMe + "]";
    }
}
