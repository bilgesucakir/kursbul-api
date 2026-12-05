package com.kursbul.api.client;

import java.time.Duration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Shared settings of the OpenStreetMap clients: the identifying User-Agent (no personal data) and short timeouts. */
final class OsmHttp {

    /** Nominatim and Overpass policies ask for an identifying User-Agent. Public on purpose; it holds no email address. */
    static final String USER_AGENT = "Kursbul/1.0 (+https://kursbul.app)";

    private OsmHttp() {
    }

    static RestClient client(String baseUrl, Duration readTimeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(readTimeout);
        return RestClient.builder().baseUrl(baseUrl).requestFactory(factory)
                .defaultHeader("User-Agent", USER_AGENT).build();
    }
}
