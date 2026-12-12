package com.github.marcel615.quantpilot.analysis.controller;

import com.github.marcel615.quantpilot.analysis.dto.request.ConditionsRequest;
import com.github.marcel615.quantpilot.analysis.dto.response.RecommendationResponse;
import com.github.marcel615.quantpilot.analysis.service.RecommendationService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/analysis/recommendations")
public class RecommendationController {
    private final RecommendationService recommendations;

    @PostMapping
    public ResponseEntity<RecommendationResponse> recommend(@RequestBody ConditionsRequest request) {
        return ResponseEntity.ok(recommendations.recommend(request));
    }
}
