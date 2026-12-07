package com.github.marcel615.quantpilot.global.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum ErrorCode {
    INVALID_CONDITIONS(HttpStatus.BAD_REQUEST, "Invalid analysis conditions"),
    UNREADABLE_CONDITIONS(HttpStatus.BAD_REQUEST, "요청 본문의 형식이 올바르지 않습니다."),
    INVALID_INSTRUMENT_SEARCH(HttpStatus.BAD_REQUEST, "Invalid instrument search"),
    TOO_MANY_INSTRUMENTS(HttpStatus.BAD_REQUEST, "Too many instruments"),
    INSTRUMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "Instrument not found"),
    MARKET_CATALOG_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "Market catalog unavailable"),
    ANALYTICS_UNAVAILABLE(HttpStatus.BAD_GATEWAY, "Analysis unavailable"),
    INCOMPLETE_ANALYSIS_RESULT(HttpStatus.BAD_GATEWAY, "Incomplete analysis result"),
    UNREADABLE_ANALYTICS_REJECTION(HttpStatus.BAD_GATEWAY, "Unreadable rejection"),
    INCOMPLETE_ANALYSIS_CONDITIONS(HttpStatus.BAD_GATEWAY, "Incomplete analysis conditions");

    private final HttpStatus status;
    private final String message;
}
