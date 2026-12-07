package com.github.marcel615.quantpilot.analysis.controller;

import com.github.marcel615.quantpilot.analysis.dto.request.ComparisonRequest;
import com.github.marcel615.quantpilot.analysis.dto.response.PortfolioComparisonResponse;
import com.github.marcel615.quantpilot.analysis.service.PortfolioComparisonService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/analysis/comparison")
public class PortfolioComparisonController {
    private final PortfolioComparisonService comparison;

    @PostMapping
    public ResponseEntity<PortfolioComparisonResponse> compare(@RequestBody ComparisonRequest request) {
        return ResponseEntity.ok(comparison.compare(request));
    }
}
