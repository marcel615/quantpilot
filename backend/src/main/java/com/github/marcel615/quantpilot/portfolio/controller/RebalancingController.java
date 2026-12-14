package com.github.marcel615.quantpilot.portfolio.controller;

import java.util.UUID;

import com.github.marcel615.quantpilot.global.security.AuthenticatedUser;
import com.github.marcel615.quantpilot.portfolio.dto.Rebalancing;
import com.github.marcel615.quantpilot.portfolio.service.RebalancingService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("postgres")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@RequiredArgsConstructor
@RequestMapping("/api/portfolios/rebalancing")
public class RebalancingController {
    private final RebalancingService service;

    @PostMapping("/{actualId}/{planId}")
    public Rebalancing.Report compare(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID actualId,
        @PathVariable UUID planId, @RequestBody Rebalancing.Amounts amounts) {
        return service.compare(user, actualId, planId, amounts);
    }

    @GetMapping("/{actualId}/{planId}/ranges")
    public Rebalancing.Ranges ranges(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID actualId,
        @PathVariable UUID planId) {
        return service.ranges(user, actualId, planId);
    }

    @PutMapping("/{actualId}/{planId}/ranges")
    public Rebalancing.Ranges save(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID actualId,
        @PathVariable UUID planId, @RequestBody Rebalancing.Ranges ranges) {
        return service.save(user, actualId, planId, ranges);
    }

    @GetMapping("/alerts")
    public Rebalancing.Alerts alerts(@AuthenticationPrincipal AuthenticatedUser user) {
        return service.alerts(user);
    }
}
