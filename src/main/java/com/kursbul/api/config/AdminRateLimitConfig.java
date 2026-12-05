package com.kursbul.api.config;

import com.kursbul.api.entity.account.enums.AccountType;
import com.kursbul.api.security.AccountPrincipal;
import com.kursbul.api.security.ratelimit.RateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * A moderate limit for the admin routes, per admin account (doc 23): {@code kursbul.rate-limit.admin-per-account-per-minute}
 * (default 120 a minute, in memory like the other limits). It only counts requests of an admin: everyone else is refused
 * with 403 by the route itself, so a manager cannot use up an admin's budget (the key is the admin's own account id).
 */
@Configuration
public class AdminRateLimitConfig implements WebMvcConfigurer {

    private final RateLimiter limiter;
    private final RateLimitProperties limits;

    public AdminRateLimitConfig(RateLimiter limiter, RateLimitProperties limits) {
        this.limiter = limiter;
        this.limits = limits;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                Authentication auth = SecurityContextHolder.getContext().getAuthentication();
                if (auth != null && auth.getPrincipal() instanceof AccountPrincipal p && p.accountType() == AccountType.ADMIN) {
                    limiter.check("admin-account", p.accountId().toString(), limits.adminPerAccountPerMinute(), Duration.ofMinutes(1));
                }
                return true;
            }
        }).addPathPatterns("/api/v1/admin/**");
    }
}
