package com.github.marcel615.quantpilot.auth.service;

import java.time.Duration;

import com.github.marcel615.quantpilot.auth.config.AuthProperties;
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
public class SignupMailSender {
    private final JavaMailSender mailSender;
    private final AuthProperties properties;

    /** @throws MailException when the SMTP server cannot be reached or rejects the message */
    public void sendCode(String email, String code, Duration validFor) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(properties.mailFrom());
        message.setTo(email);
        message.setSubject("[QuantPilot] 이메일 인증번호");
        message.setText("QuantPilot 가입 인증번호는 " + code + " 입니다.\n"
            + validFor.toMinutes() + "분 안에 가입 화면에 입력해 주세요.\n"
            + "본인이 요청하지 않았다면 이 메일을 무시해 주세요.");
        mailSender.send(message);
    }
}
