package com.kursbul.api.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Turns away a request on the matched routes whose body is longer than {@code maxBytes} (413, plain text) before the
 * container reads the form. Used for the Apple Android callback: Apple's form is a few KB. A body of unknown length
 * (chunked) is refused too, since its size cannot be checked in advance. Not a Spring bean on purpose (it would also be
 * registered in the servlet container); SecurityConfig adds it to the chain.
 */
public class RequestSizeLimitFilter extends OncePerRequestFilter {

    private final RequestMatcher matcher;
    private final long maxBytes;

    public RequestSizeLimitFilter(RequestMatcher matcher, long maxBytes) {
        this.matcher = matcher;
        this.maxBytes = maxBytes;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (matcher.matches(request) && (request.getContentLengthLong() > maxBytes || request.getHeader("Transfer-Encoding") != null)) {
            response.setStatus(HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE);
            response.setContentType("text/plain;charset=UTF-8");
            response.setHeader("Cache-Control", "no-store");
            response.getOutputStream().write("The request is too big.".getBytes(StandardCharsets.UTF_8));
            return;
        }
        chain.doFilter(request, response);
    }
}
