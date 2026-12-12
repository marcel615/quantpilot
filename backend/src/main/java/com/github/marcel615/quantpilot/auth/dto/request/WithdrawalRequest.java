package com.github.marcel615.quantpilot.auth.dto.request;

import java.util.UUID;

import com.github.marcel615.quantpilot.global.validation.MaxUtf8Bytes;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * The current password proves that the signed-in person, not just whoever holds the session, closes the account. The
 * user id is the account the person confirmed on screen; the session may have changed to another user since then (a
 * sign-in in another tab), and that account must not be deleted.
 */
public record WithdrawalRequest(
    @NotNull(message = "탈퇴할 계정을 확인할 수 없습니다. 화면을 새로고침해 주세요.")
    UUID userId,
    @NotBlank(message = "현재 비밀번호를 입력해 주세요.")
    @Size(max = 64, message = "비밀번호는 64자 이하여야 합니다.")
    @MaxUtf8Bytes(value = 72, message = "비밀번호가 너무 깁니다. 더 짧게 입력해 주세요.")
    String password
) {
    @Override
    public String toString() {
        return "WithdrawalRequest[userId=" + userId + ", password=***]";
    }
}
