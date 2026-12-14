package com.github.marcel615.quantpilot.analysis.controller;

import com.github.marcel615.quantpilot.analysis.dto.request.BacktestRequest;
import com.github.marcel615.quantpilot.analysis.dto.response.BacktestResponse;
import com.github.marcel615.quantpilot.analysis.service.BacktestService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/analysis/backtest")
public class BacktestController {
    private final BacktestService backtest;

    @PostMapping
    public ResponseEntity<BacktestResponse> run(@Valid @RequestBody BacktestRequest request) {
        return ResponseEntity.ok(backtest.run(request));
    }
}
