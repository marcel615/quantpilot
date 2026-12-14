package com.github.marcel615.quantpilot.watchlist.controller;

import java.net.URI;

import com.github.marcel615.quantpilot.global.exception.BusinessException;
import com.github.marcel615.quantpilot.global.exception.ErrorCode;
import com.github.marcel615.quantpilot.global.exception.FieldError;
import com.github.marcel615.quantpilot.global.security.AuthenticatedUser;
import com.github.marcel615.quantpilot.watchlist.dto.request.WatchlistAddRequest;
import com.github.marcel615.quantpilot.watchlist.dto.response.WatchlistItemResponse;
import com.github.marcel615.quantpilot.watchlist.dto.response.WatchlistResponse;
import com.github.marcel615.quantpilot.watchlist.service.WatchlistService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("postgres")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@RequiredArgsConstructor
@RequestMapping("/api/watchlist")
public class WatchlistController {
    private static final Pattern SYMBOL = Pattern.compile("[A-Z0-9]{1,12}([.-][A-Z0-9]{1,4})?");

    private final WatchlistService watchlist;

    @GetMapping
    public WatchlistResponse list(@AuthenticationPrincipal AuthenticatedUser user) {
        return new WatchlistResponse(watchlist.list(user));
    }

    @PostMapping
    public ResponseEntity<WatchlistItemResponse> add(
        @AuthenticationPrincipal AuthenticatedUser user,
        @Valid @RequestBody WatchlistAddRequest request
    ) {
        WatchlistItemResponse created = watchlist.add(user, request.symbol());
        return ResponseEntity.created(URI.create("/api/watchlist/" + created.symbol())).body(created);
    }

    @DeleteMapping("/{symbol}")
    public ResponseEntity<Void> remove(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable String symbol) {
        if (!SYMBOL.matcher(symbol).matches()) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST,
                List.of(new FieldError("symbol", "종목은 대문자 티커 형식이어야 합니다.")));
        }
        watchlist.remove(user, symbol);
        return ResponseEntity.noContent().build();
    }
}
