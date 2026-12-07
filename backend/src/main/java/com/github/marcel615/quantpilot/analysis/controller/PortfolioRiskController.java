package com.github.marcel615.quantpilot.analysis.controller;

import com.github.marcel615.quantpilot.analysis.dto.request.ConditionsRequest;
import com.github.marcel615.quantpilot.analysis.dto.response.PortfolioRiskResponse;
import com.github.marcel615.quantpilot.analysis.service.PortfolioRiskService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/analysis/risk")
public class PortfolioRiskController {
    private final PortfolioRiskService risk;

    @PostMapping
    public ResponseEntity<PortfolioRiskResponse> analyze(@RequestBody ConditionsRequest request) {
        return ResponseEntity.ok(risk.analyze(request));
    }
}
