package com.github.marcel615.quantpilot.global.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Applies the account check to the personal data of an account: the watchlist and the portfolios. */
@Configuration
@Profile("postgres")
public class AccountHeaderConfig implements WebMvcConfigurer {
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new AccountHeaderInterceptor()).addPathPatterns("/api/watchlist/**", "/api/portfolios/**");
    }
}
