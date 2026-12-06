package com.kursbul.api.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.kursbul.api.config.ImageProperties;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The R2 client against a tiny HTTP server on the loopback address of this machine (127.0.0.1, a random port): no internet,
 * no Cloudflare. It checks what is put on the wire: path-style address, region "auto" in the signature, content type, cache
 * header, and the list-then-delete of a prefix.
 */
class R2ImageStorageTest {

    private record Seen(String method, String uri, Map<String, String> headers, byte[] body) {
    }

    private HttpServer server;
    private final List<Seen> seen = new CopyOnWriteArrayList<>();
    private volatile int status = 200;
    private R2ImageStorage storage;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            Map<String, String> headers = new java.util.HashMap<>();
            exchange.getRequestHeaders().forEach((k, v) -> headers.put(k.toLowerCase(), String.join(",", v)));
            byte[] body = exchange.getRequestBody().readAllBytes();
            String method = exchange.getRequestMethod();
            String uri = exchange.getRequestURI().toString();
            seen.add(new Seen(method, uri, headers, body));
            byte[] answer = new byte[0];
            int code = status;
            if (status == 200 && method.equals("GET") && uri.contains("list-type=2")) {
                answer = ("<?xml version=\"1.0\" encoding=\"UTF-8\"?><ListBucketResult xmlns=\"http://s3.amazonaws.com/doc/2006-03-01/\">"
                        + "<Name>kursbul-images</Name><IsTruncated>false</IsTruncated>"
                        + "<Contents><Key>img/aaaa/320.jpg</Key></Contents><Contents><Key>img/aaaa/800.jpg</Key></Contents></ListBucketResult>")
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/xml");
            } else if (method.equals("DELETE") && status == 200) {
                code = 204;
            }
            exchange.sendResponseHeaders(code, answer.length == 0 ? -1 : answer.length);
            if (answer.length > 0) {
                exchange.getResponseBody().write(answer);
            }
            exchange.close();
        });
        server.start();
        String endpoint = "http://127.0.0.1:" + server.getAddress().getPort();
        storage = new R2ImageStorage(new ImageProperties(endpoint, "test-access-key", "test-secret-key", "kursbul-images",
                "https://images.example.test/", "./unused", "http://localhost/unused", 1, 1, 1, 1, Duration.ofSeconds(1)));
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void aPutIsPathStyleSignedForRegionAutoAndCarriesTypeAndCacheHeader() {
        storage.put("img/aaaa/320.jpg", new byte[] {1, 2, 3}, "image/jpeg");
        assertThat(seen).hasSize(1);
        Seen s = seen.get(0);
        assertThat(s.method()).isEqualTo("PUT");
        assertThat(s.uri()).isEqualTo("/kursbul-images/img/aaaa/320.jpg"); // path style: the bucket is in the path, not in the host name
        assertThat(s.headers().get("content-type")).isEqualTo("image/jpeg");
        assertThat(s.headers().get("cache-control")).isEqualTo("public, max-age=31536000, immutable");
        assertThat(s.headers().get("authorization")).contains("Credential=test-access-key/").contains("/auto/s3/aws4_request");
        assertThat(s.body()).as("plain http uses the aws-chunked framing; the bytes are inside").containsSequence((byte) 1, (byte) 2, (byte) 3);
    }

    @Test
    void aPngIsSentAsPng() {
        storage.put("img/aaaa/128.png", new byte[] {9}, "image/png");
        assertThat(seen.get(0).headers().get("content-type")).isEqualTo("image/png");
    }

    @Test
    void deletingAPrefixListsItAndDeletesEveryFile() {
        storage.deleteByPrefix("img/aaaa/");
        assertThat(seen.get(0).method()).isEqualTo("GET");
        assertThat(seen.get(0).uri()).startsWith("/kursbul-images?").contains("list-type=2").contains("prefix=img%2Faaaa%2F");
        assertThat(seen.stream().filter(s -> s.method().equals("DELETE")).map(Seen::uri))
                .containsExactlyInAnyOrder("/kursbul-images/img/aaaa/320.jpg", "/kursbul-images/img/aaaa/800.jpg");
    }

    @Test
    void aFailureBecomesAnImageStorageExceptionWithoutSecretsOrKeys() {
        status = 500;
        assertThatThrownBy(() -> storage.put("img/aaaa/320.jpg", new byte[] {1}, "image/jpeg"))
                .isInstanceOf(ImageStorageException.class)
                .hasMessageNotContaining("test-secret-key").hasMessageNotContaining("test-access-key").hasMessageNotContaining("img/aaaa");
        assertThatThrownBy(() -> storage.deleteByPrefix("img/aaaa/")).isInstanceOf(ImageStorageException.class);
    }

    @Test
    void publicUrlsUseThePublicBaseNeverTheBucketEndpoint() {
        assertThat(storage.publicUrl("img/aaaa/320.jpg")).isEqualTo("https://images.example.test/img/aaaa/320.jpg");
        assertThat(storage.publicUrl("img/aaaa/320.jpg")).doesNotContain("127.0.0.1").doesNotContain("kursbul-images");
        assertThat(storage.isAvailable()).isTrue();
    }
}
