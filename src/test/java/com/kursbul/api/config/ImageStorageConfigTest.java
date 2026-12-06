package com.kursbul.api.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.kursbul.api.client.ImageStorage;
import com.kursbul.api.client.LocalImageStorage;
import com.kursbul.api.client.NotConfiguredImageStorage;
import com.kursbul.api.client.R2ImageStorage;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

/** Which image storage a profile gets (doc 25, docs/setup/r2.md), and what stops a production start. */
class ImageStorageConfigTest {

    private static ImageProperties props(String endpoint, String key, String secret, String bucket, String base) {
        return new ImageProperties(endpoint, key, secret, bucket, base, "./local-images", "http://localhost:8080/local-images", 10_485_760, 40_000_000,
                10_000, 2, Duration.ofSeconds(10));
    }

    private static final ImageProperties NONE = props("", "", "", "", "");
    private static final ImageProperties ALL = props("https://acct.r2.cloudflarestorage.com", "key", "secret", "kursbul-images", "https://images.kursbul.app");

    private static MockEnvironment env(String... profiles) {
        MockEnvironment e = new MockEnvironment();
        e.setActiveProfiles(profiles);
        return e;
    }

    private static ImageStorage pick(ImageProperties p, MockEnvironment e) {
        return new ImageStorageConfig().imageStorage(p, e);
    }

    @Test
    void prodWithoutR2StartsWithNoStorage() {
        ImageStorage s = pick(NONE, env("prod"));
        assertThat(s).isInstanceOf(NotConfiguredImageStorage.class);
        assertThat(s.isAvailable()).isFalse();
    }

    @Test
    void anyNonLocalProfileWithoutR2HasNoStorage() {
        assertThat(pick(NONE, env()).isAvailable()).isFalse();
        assertThat(pick(NONE, env("test")).isAvailable()).isFalse();
    }

    @Test
    void theLocalProfileWithoutR2UsesALocalFolder() {
        assertThat(pick(NONE, env("local"))).isInstanceOf(LocalImageStorage.class);
    }

    @Test
    void r2SettingsGiveR2OnEveryProfileAndUsePublicBaseUrls() {
        for (MockEnvironment e : new MockEnvironment[] {env("prod"), env("local"), env()}) {
            ImageStorage s = pick(ALL, e);
            assertThat(s).isInstanceOf(R2ImageStorage.class);
            assertThat(s.isAvailable()).isTrue();
            assertThat(s.publicUrl("img/x/320.jpg")).isEqualTo("https://images.kursbul.app/img/x/320.jpg");
        }
    }

    @Test
    void aHalfFinishedR2SetupStopsProdButNotTheLocalProfile() {
        ImageProperties partly = props("https://acct.r2.cloudflarestorage.com", "key", "", "kursbul-images", "");
        assertThatThrownBy(() -> pick(partly, env("prod"))).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("R2_SECRET_ACCESS_KEY").hasMessageContaining("R2_PUBLIC_BASE_URL")
                .hasMessageNotContaining("key,").hasMessageNotContaining("kursbul-images");
        assertThat(pick(partly, env("local"))).isInstanceOf(LocalImageStorage.class);
        assertThat(pick(partly, env("test")).isAvailable()).isFalse();
    }

    @Test
    void prodNeedsHttpsAddresses() {
        assertThatThrownBy(() -> pick(props("http://acct.example.test", "k", "s", "b", "https://images.kursbul.app"), env("prod")))
                .hasMessageContaining("R2_ENDPOINT must start with https://");
        assertThatThrownBy(() -> pick(props("https://acct.example.test", "k", "s", "b", "http://images.kursbul.app"), env("prod")))
                .hasMessageContaining("R2_PUBLIC_BASE_URL must start with https://");
        assertThatCode(() -> pick(ALL, env("prod"))).doesNotThrowAnyException();
    }

    @Test
    void thePropertiesNeverPrintTheKeys() {
        assertThat(ALL.toString()).doesNotContain("secret").doesNotContain("key").doesNotContain("r2.cloudflarestorage");
        assertThat(ALL.missingR2Settings()).isEmpty();
        assertThat(NONE.missingR2Settings()).containsExactly("R2_ENDPOINT", "R2_ACCESS_KEY_ID", "R2_SECRET_ACCESS_KEY", "R2_BUCKET", "R2_PUBLIC_BASE_URL");
    }
}
