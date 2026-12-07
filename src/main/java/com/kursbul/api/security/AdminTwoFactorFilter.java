package com.kursbul.api.security;

import com.kursbul.api.entity.account.enums.AccountType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.function.Predicate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * An admin without two-factor switched on may not call {@code /api/v1/admin/**}: 403 {@code ADMIN_2FA_REQUIRED}, so the web can send the
 * admin to the enrolment (docs 13 and 23). The enrolment routes are not under that path. Only accounts of type ADMIN are looked at (anyone else
 * is refused by the route itself), and the answer comes from the database on every request. Runs after the token is authenticated and the email
 * checked; switched off by {@code kursbul.admin.require-2fa=false} (tests only).
 */
public class AdminTwoFactorFilter extends OncePerRequestFilter {

    private final RequestMatcher adminRoutes;
    private final boolean required;
    private final Predicate<UUID> twoFactorOn;

    public AdminTwoFactorFilter(RequestMatcher adminRoutes, boolean required, Predicate<UUID> twoFactorOn) {
        this.adminRoutes = adminRoutes;
        this.required = required;
        this.twoFactorOn = twoFactorOn;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (required && adminRoutes.matches(request)) {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.getPrincipal() instanceof AccountPrincipal p && p.accountType() == AccountType.ADMIN
                    && !twoFactorOn.test(p.accountId())) {
                JsonSecurityResponses.write(response, HttpServletResponse.SC_FORBIDDEN, "ADMIN_2FA_REQUIRED",
                        "Two-factor sign-in must be switched on for this admin account first.");
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
