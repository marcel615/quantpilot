package com.github.marcel615.quantpilot.auth.service;

import java.time.Duration;

import com.github.marcel615.quantpilot.auth.config.AuthProperties;
import com.github.marcel615.quantpilot.auth.entity.VerificationPurpose;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

/** Sends the verification code over the SMTP server configured with {@code spring.mail.*}. */
@Component
@Profile("postgres")
@RequiredArgsConstructor
public class VerificationMailSender {
    private final JavaMailSender mailSender;
    private final AuthProperties properties;

    /** @throws MailException when the SMTP server cannot be reached or rejects the message */
    public void sendCode(VerificationPurpose purpose, String email, String code, Duration validFor) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(properties.mailFrom());
        message.setTo(email);
        Wording wording = wordingOf(purpose);
        message.setSubject(wording.subject());
        message.setText("QuantPilot " + wording.action() + " 인증번호는 " + code + " 입니다.\n"
            + validFor.toMinutes() + "분 안에 " + wording.screen() + "에 입력해 주세요.\n"
            + "본인이 요청하지 않았다면 이 메일을 무시해 주세요.");
        mailSender.send(message);
    }

    private static Wording wordingOf(VerificationPurpose purpose) {
        return switch (purpose) {
            case SIGNUP -> new Wording("[QuantPilot] 이메일 인증번호", "가입", "가입 화면");
            case PASSWORD_RESET -> new Wording("[QuantPilot] 비밀번호 재설정 인증번호", "비밀번호 재설정", "비밀번호 재설정 화면");
        };
    }

    private record Wording(String subject, String action, String screen) {}
}
