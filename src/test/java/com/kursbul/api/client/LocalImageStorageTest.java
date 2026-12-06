package com.kursbul.api.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.kursbul.api.config.ImageProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The folder storage of the local profile: writes under its folder only. */
class LocalImageStorageTest {

    @TempDir
    Path dir;

    private LocalImageStorage storage() {
        return new LocalImageStorage(new ImageProperties("", "", "", "", "", dir.resolve("pics").toString(), "http://localhost:8080/local-images/",
                1, 1, 1, 1, Duration.ofSeconds(1)));
    }

    @Test
    void putAndDeleteByPrefix() throws IOException {
        LocalImageStorage s = storage();
        s.put("img/aaaa/320.jpg", new byte[] {1, 2}, "image/jpeg");
        s.put("img/aaaa/800.jpg", new byte[] {3}, "image/jpeg");
        s.put("img/bbbb/320.jpg", new byte[] {4}, "image/jpeg");
        assertThat(Files.readAllBytes(s.root().resolve("img/aaaa/320.jpg"))).containsExactly(1, 2);
        s.deleteByPrefix("img/aaaa/");
        assertThat(s.root().resolve("img/aaaa")).doesNotExist();
        assertThat(s.root().resolve("img/bbbb/320.jpg")).exists();
        s.deleteByPrefix("img/aaaa/"); // already gone: harmless
        assertThat(s.publicUrl("img/bbbb/320.jpg")).isEqualTo("http://localhost:8080/local-images/img/bbbb/320.jpg");
        assertThat(s.isAvailable()).isTrue();
    }

    @Test
    void aKeyCannotLeaveTheFolder() {
        LocalImageStorage s = storage();
        for (String key : new String[] {"../evil.jpg", "img/../../evil.jpg", "", "/etc/passwd", ".."}) {
            assertThatThrownBy(() -> s.put(key, new byte[] {1}, "image/jpeg")).as(key).isInstanceOf(ImageStorageException.class);
            assertThatThrownBy(() -> s.deleteByPrefix(key)).as(key).isInstanceOf(ImageStorageException.class);
        }
        assertThat(dir.resolve("evil.jpg")).doesNotExist();
    }
}
