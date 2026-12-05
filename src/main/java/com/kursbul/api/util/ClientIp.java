package com.kursbul.api.util;

import jakarta.servlet.http.HttpServletRequest;

/**
 * The client address used for rate limits.
 * <p>Only {@code getRemoteAddr()} is used; this class never reads headers itself. On profile prod (Render) Tomcat's
 * RemoteIpValve (application-prod.yml: server.forward-headers-strategy native + server.tomcat.remoteip) rewrites the
 * remote address from X-Forwarded-For, but only when the TCP peer is a trusted internal proxy (private ranges, i.e.
 * Render's load balancer). Headers from any other peer are ignored, so a client cannot choose its own address.
 * Locally and in tests there is no proxy and the TCP peer is used.
 * <p>The API DNS record is "DNS only" at Cloudflare. If it is ever proxied through Cloudflare, CF-Connecting-IP
 * handling must be added first (docs/setup/render.md); until then do not turn the proxy on.
 */
public final class ClientIp {

    private ClientIp() {
    }

    public static String of(HttpServletRequest request) {
        String addr = request.getRemoteAddr();
        return addr == null ? "unknown" : addr;
    }
}
