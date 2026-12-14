package com.github.marcel615.quantpilot.watchlist.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record WatchlistAddRequest(
    @NotBlank(message = "종목을 입력해 주세요.")
    @Pattern(regexp = "[A-Z0-9]{1,12}([.-][A-Z0-9]{1,4})?", message = "종목은 대문자 티커 형식이어야 합니다.")
    String symbol
) {}
