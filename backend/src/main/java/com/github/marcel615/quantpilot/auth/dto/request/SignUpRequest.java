package com.github.marcel615.quantpilot.auth.dto.request;

import com.github.marcel615.quantpilot.global.validation.MaxUtf8Bytes;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record SignUpRequest(
    @NotBlank(message = "이메일을 입력해 주세요.")
    @Size(max = 254, message = "이메일은 254자 이하여야 합니다.")
    @Pattern(regexp = EMAIL_PATTERN, message = "이메일 형식을 확인해 주세요.")
    String email,
    @NotBlank(message = "닉네임을 입력해 주세요.")
    @Pattern(regexp = NICKNAME_PATTERN, message = "닉네임은 앞뒤 공백 없이 2~20자여야 합니다.")
    String nickname,
    @NotBlank(message = "비밀번호를 입력해 주세요.")
    @Pattern(regexp = PASSWORD_PATTERN, message = "비밀번호는 8~64자이며 영문자와 숫자를 각각 포함해야 합니다.")
    @MaxUtf8Bytes(value = 72, message = "비밀번호가 너무 깁니다. 더 짧게 입력해 주세요.")
    String password,
    @NotBlank(message = "이메일 인증이 필요합니다.")
    @Size(max = 64, message = "이메일 인증 정보가 올바르지 않습니다.")
    String verificationToken
) {
    /**
     * ASCII addresses only, without the characters a mail parser reads as address syntax ({@code <>,;:"()[]\}). The
     * email is the key of the per-email limits and of the unique account, so it has to equal the address that the mail
     * is delivered to. Surrounding whitespace is allowed because the email is trimmed before it is used.
     */
    public static final String EMAIL_PATTERN =
        "^\\s*[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+\\s*$";
    static final String NICKNAME_PATTERN = "^[^\\p{Cntrl}\\s](?:[^\\p{Cntrl}]{0,18}[^\\p{Cntrl}\\s])$";
    static final String PASSWORD_PATTERN = "^(?=.*[A-Za-z])(?=.*[0-9])[^\\p{Cntrl}]{8,64}$";

    @Override
    public String toString() {
        return "SignUpRequest[email=" + email + ", nickname=" + nickname + ", password=***, verificationToken=***]";
    }
}
