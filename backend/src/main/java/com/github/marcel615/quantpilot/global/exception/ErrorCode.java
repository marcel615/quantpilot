package com.github.marcel615.quantpilot.global.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

/** HTTP status, stable service error code and a user-safe default message of every API failure. */
@Getter
@RequiredArgsConstructor
public enum ErrorCode {
    INVALID_CONDITIONS(HttpStatus.BAD_REQUEST, "ANALYSIS_INVALID_CONDITIONS", "분석 조건을 확인해 주세요."),
    INVALID_REQUEST_BODY(HttpStatus.BAD_REQUEST, "REQUEST_BODY_UNREADABLE", "요청 본문의 형식이 올바르지 않습니다."),
    INVALID_REQUEST(HttpStatus.BAD_REQUEST, "REQUEST_INVALID", "요청 값을 확인해 주세요."),
    INVALID_INSTRUMENT_SEARCH(HttpStatus.BAD_REQUEST, "MARKET_INVALID_SEARCH", "종목 검색 조건을 확인해 주세요."),
    TOO_MANY_INSTRUMENTS(HttpStatus.BAD_REQUEST, "MARKET_TOO_MANY_INSTRUMENTS", "한 번에 확인할 수 있는 종목은 40개까지입니다."),
    INSTRUMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "MARKET_INSTRUMENT_NOT_FOUND", "지원하지 않는 종목입니다."),
    RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND, "REQUEST_NOT_FOUND", "요청한 경로를 찾을 수 없습니다."),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "REQUEST_METHOD_NOT_ALLOWED", "지원하지 않는 요청 방식입니다."),
    NOT_ACCEPTABLE(HttpStatus.NOT_ACCEPTABLE, "REQUEST_NOT_ACCEPTABLE", "요청한 응답 형식을 제공할 수 없습니다."),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "REQUEST_UNSUPPORTED_MEDIA_TYPE", "지원하지 않는 요청 본문 형식입니다."),
    MARKET_CATALOG_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "MARKET_CATALOG_UNAVAILABLE",
        "종목 목록을 불러오지 못했습니다. 잠시 후 다시 시도해 주세요."),
    ANALYTICS_UNAVAILABLE(HttpStatus.BAD_GATEWAY, "ANALYSIS_UNAVAILABLE",
        "분석 서비스를 사용할 수 없습니다. 잠시 후 다시 시도해 주세요."),
    INCOMPLETE_ANALYSIS_RESULT(HttpStatus.BAD_GATEWAY, "ANALYSIS_INCOMPLETE_RESULT",
        "분석 결과가 완전하지 않습니다. 잠시 후 다시 시도해 주세요."),
    UNREADABLE_ANALYTICS_REJECTION(HttpStatus.BAD_GATEWAY, "ANALYSIS_UNREADABLE_REJECTION",
        "분석 서비스의 응답을 확인할 수 없습니다. 잠시 후 다시 시도해 주세요."),
    INCOMPLETE_ANALYSIS_CONDITIONS(HttpStatus.BAD_GATEWAY, "ANALYSIS_INCOMPLETE_CONDITIONS",
        "확정된 분석 조건이 완전하지 않습니다. 잠시 후 다시 시도해 주세요."),
    INSUFFICIENT_ANALYSIS_DATA(HttpStatus.UNPROCESSABLE_ENTITY, "ANALYSIS_INSUFFICIENT_DATA",
        "분석에 필요한 가격 데이터가 부족합니다. 분석 기간이나 종목을 바꿔 주세요."),
    MARKET_DATA_UNAVAILABLE(HttpStatus.BAD_GATEWAY, "ANALYSIS_DATA_SOURCE_UNAVAILABLE",
        "시세 공급원을 사용할 수 없습니다. 잠시 후 다시 시도해 주세요."),
    EMAIL_ALREADY_REGISTERED(HttpStatus.CONFLICT, "AUTH_EMAIL_ALREADY_REGISTERED", "이미 가입한 이메일입니다."),
    CODE_RESEND_TOO_SOON(HttpStatus.TOO_MANY_REQUESTS, "AUTH_CODE_RESEND_TOO_SOON",
        "인증번호는 1분 간격으로 다시 받을 수 있습니다. 잠시 후 다시 시도해 주세요."),
    CODE_SEND_LIMIT_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS, "AUTH_CODE_SEND_LIMIT_EXCEEDED",
        "인증번호 요청이 너무 많습니다. 1시간 뒤에 다시 시도해 주세요."),
    CODE_INVALID(HttpStatus.BAD_REQUEST, "AUTH_CODE_INVALID", "인증번호가 일치하지 않습니다. 다시 확인해 주세요."),
    CODE_EXPIRED(HttpStatus.GONE, "AUTH_CODE_EXPIRED", "인증번호가 만료되었거나 없습니다. 새 인증번호를 받아 주세요."),
    CODE_TOO_MANY_ATTEMPTS(HttpStatus.TOO_MANY_REQUESTS, "AUTH_CODE_TOO_MANY_ATTEMPTS",
        "인증번호를 여러 번 잘못 입력했습니다. 새 인증번호를 받아 주세요."),
    VERIFICATION_REQUIRED(HttpStatus.BAD_REQUEST, "AUTH_VERIFICATION_REQUIRED",
        "이메일 인증이 필요하거나 인증이 만료되었습니다. 인증번호를 다시 확인해 주세요."),
    AUTHENTICATION_REQUIRED(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "로그인이 필요합니다. 다시 로그인해 주세요."),
    ACCOUNT_CHANGED(HttpStatus.CONFLICT, "AUTH_ACCOUNT_CHANGED",
        "이 화면을 연 뒤 다른 탭에서 계정이 바뀌었습니다. 현재 계정으로 화면을 다시 불러옵니다."),
    ACCESS_DENIED(HttpStatus.FORBIDDEN, "AUTH_FORBIDDEN", "이 요청을 수행할 권한이 없습니다."),
    CSRF_TOKEN_INVALID(HttpStatus.FORBIDDEN, "AUTH_CSRF_INVALID",
        "보안 확인이 만료되었습니다. 페이지를 새로고침한 뒤 다시 시도해 주세요."),
    LOGIN_FAILED(HttpStatus.UNAUTHORIZED, "AUTH_LOGIN_FAILED", "이메일 또는 비밀번호가 올바르지 않습니다."),
    LOGIN_TOO_MANY_ATTEMPTS(HttpStatus.TOO_MANY_REQUESTS, "AUTH_LOGIN_TOO_MANY_ATTEMPTS",
        "로그인 시도가 너무 많습니다. 잠시 후(최대 15분) 다시 시도해 주세요."),
    CURRENT_PASSWORD_INVALID(HttpStatus.BAD_REQUEST, "AUTH_CURRENT_PASSWORD_INVALID",
        "현재 비밀번호가 올바르지 않습니다."),
    PASSWORD_CHANGE_TOO_MANY_ATTEMPTS(HttpStatus.TOO_MANY_REQUESTS, "AUTH_PASSWORD_CHANGE_TOO_MANY_ATTEMPTS",
        "현재 비밀번호를 여러 번 잘못 입력했습니다. 잠시 후(최대 15분) 다시 시도해 주세요."),
    ACCOUNT_MISMATCH(HttpStatus.CONFLICT, "AUTH_ACCOUNT_MISMATCH",
        "로그인한 계정이 바뀌었습니다. 현재 계정을 다시 확인한 뒤 시도해 주세요."),
    WITHDRAWAL_TOO_MANY_ATTEMPTS(HttpStatus.TOO_MANY_REQUESTS, "AUTH_WITHDRAWAL_TOO_MANY_ATTEMPTS",
        "현재 비밀번호를 여러 번 잘못 입력했습니다. 잠시 후(최대 15분) 다시 시도해 주세요."),
    WATCHLIST_ALREADY_REGISTERED(HttpStatus.CONFLICT, "WATCHLIST_ALREADY_REGISTERED", "이미 관심 종목에 등록된 종목입니다."),
    WATCHLIST_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "WATCHLIST_LIMIT_EXCEEDED",
        "관심 종목은 100개까지 등록할 수 있습니다. 다른 종목을 해제한 뒤 다시 시도해 주세요."),
    PORTFOLIO_NOT_FOUND(HttpStatus.NOT_FOUND, "PORTFOLIO_NOT_FOUND", "포트폴리오를 찾을 수 없습니다."),
    PORTFOLIO_NAME_TAKEN(HttpStatus.CONFLICT, "PORTFOLIO_NAME_TAKEN",
        "같은 이름의 포트폴리오가 이미 있습니다. 다른 이름을 입력해 주세요."),
    PORTFOLIO_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "PORTFOLIO_LIMIT_EXCEEDED",
        "포트폴리오는 20개까지 만들 수 있습니다. 쓰지 않는 포트폴리오를 삭제한 뒤 다시 시도해 주세요."),
    PORTFOLIO_NOT_A_PLAN(HttpStatus.CONFLICT, "PORTFOLIO_NOT_A_PLAN", "투자 계획만 실제 투자로 전환할 수 있습니다."),
    PORTFOLIO_ALREADY_CONVERTED(HttpStatus.CONFLICT, "PORTFOLIO_ALREADY_CONVERTED",
        "이미 실제 투자로 전환한 투자 계획입니다. 전환한 실제 투자를 삭제하면 다시 전환할 수 있습니다."),
    PORTFOLIO_NO_HOLDINGS(HttpStatus.CONFLICT, "PORTFOLIO_NO_HOLDINGS",
        "등록한 실제 보유 자산이 없습니다. 보유 자산을 먼저 등록해 주세요."),
    PORTFOLIO_INVALID_REBALANCING(HttpStatus.BAD_REQUEST, "PORTFOLIO_INVALID_REBALANCING",
        "리밸런싱 입력값을 확인해 주세요."),
    PORTFOLIO_REVISION_NOT_FOUND(HttpStatus.NOT_FOUND, "PORTFOLIO_REVISION_NOT_FOUND", "변경 이력을 찾을 수 없습니다."),
    PORTFOLIO_NO_PREVIOUS_REVISION(HttpStatus.CONFLICT, "PORTFOLIO_NO_PREVIOUS_REVISION",
        "처음 기록한 구성은 비교할 이전 구성이 없습니다."),
    PORTFOLIO_REVISION_NOT_COMPARABLE(HttpStatus.CONFLICT, "PORTFOLIO_REVISION_NOT_COMPARABLE",
        "이 변경은 종목과 비중·수량이 그대로여서 비교할 구성 차이가 없습니다."),
    PORTFOLIO_REANALYSIS_ONLY_PLAN(HttpStatus.CONFLICT, "PORTFOLIO_REANALYSIS_ONLY_PLAN",
        "투자 계획의 목표 비중만 재분석할 수 있습니다."),
    PORTFOLIO_REANALYSIS_NOT_FOUND(HttpStatus.NOT_FOUND, "PORTFOLIO_REANALYSIS_NOT_FOUND", "재분석 결과를 찾을 수 없습니다."),
    PORTFOLIO_REANALYSIS_DECIDED(HttpStatus.CONFLICT, "PORTFOLIO_REANALYSIS_DECIDED",
        "이미 승인하거나 거절한 재분석입니다. 다시 재분석해 주세요."),
    PORTFOLIO_CHANGED_SINCE_ANALYSIS(HttpStatus.CONFLICT, "PORTFOLIO_CHANGED_SINCE_ANALYSIS",
        "재분석한 뒤 투자 계획이 바뀌었습니다. 현재 계획으로 다시 재분석해 주세요."),
    PORTFOLIO_PROPOSAL_NOT_APPLICABLE(HttpStatus.CONFLICT, "PORTFOLIO_PROPOSAL_NOT_APPLICABLE",
        "이 추천안은 투자 계획에 적용할 수 없습니다."),
    EMAIL_DELIVERY_FAILED(HttpStatus.BAD_GATEWAY, "AUTH_EMAIL_DELIVERY_FAILED",
        "인증 메일을 보내지 못했습니다. 잠시 후 다시 시도해 주세요."),
    INTERNAL_SERVER_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "SERVER_INTERNAL_ERROR",
        "서버에서 요청을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.");

    private final HttpStatus status;
    private final String code;
    private final String message;

    /** Picks the code for a failure raised by the web framework before or around a controller. */
    public static ErrorCode forFramework(HttpStatusCode status) {
        return switch (status.value()) {
            case 404 -> RESOURCE_NOT_FOUND;
            case 405 -> METHOD_NOT_ALLOWED;
            case 406 -> NOT_ACCEPTABLE;
            case 415 -> UNSUPPORTED_MEDIA_TYPE;
            default -> status.is5xxServerError() ? INTERNAL_SERVER_ERROR : INVALID_REQUEST;
        };
    }
}
