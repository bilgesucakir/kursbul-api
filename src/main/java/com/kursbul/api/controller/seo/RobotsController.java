package com.kursbul.api.controller.seo;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * robots.txt of api.kursbul.app (docs/seo in the web repo). Search engines may fetch only the public read endpoints the web
 * pages need when Google renders them (course and kurum pages, search, reference lists); everything else is off limits.
 * Every API response also carries "X-Robots-Tag: noindex" (SecurityConfig), so no API URL is ever listed in search results.
 */
@RestController
public class RobotsController {

    static final String ROBOTS = """
            User-agent: *
            Allow: /api/v1/courses/search
            Allow: /api/v1/courses/map
            Allow: /api/v1/courses/*/public
            Allow: /api/v1/providers/search
            Allow: /api/v1/providers/*/public
            Allow: /api/v1/reference/
            Allow: /api/v1/legal/versions
            Disallow: /
            """;

    @GetMapping(value = "/robots.txt", produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<String> robots() {
        return ResponseEntity.ok().contentType(MediaType.TEXT_PLAIN).body(ROBOTS);
    }
}
