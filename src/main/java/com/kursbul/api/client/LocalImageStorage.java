package com.kursbul.api.client;

import com.kursbul.api.config.ImageProperties;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

/**
 * Keeps the files in a local folder ({@code kursbul.images.local-dir}) when no R2 settings are given. Only used on the local
 * profile; the API serves the folder under {@code /local-images/**} on that profile only (LocalImagesWebConfig). A key that
 * would leave the folder is refused.
 */
public class LocalImageStorage implements ImageStorage {

    private final Path root;
    private final String publicBase;

    public LocalImageStorage(ImageProperties props) {
        this.root = Path.of(props.localDir()).toAbsolutePath().normalize();
        String base = props.localBaseUrl().trim();
        this.publicBase = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }

    public Path root() {
        return root;
    }

    @Override
    public boolean isAvailable() {
        return true;
    }

    @Override
    public void put(String key, byte[] bytes, String contentType) {
        Path target = resolve(key);
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, bytes);
        } catch (IOException e) {
            throw new ImageStorageException("Writing a local image file failed.");
        }
    }

    @Override
    public void deleteByPrefix(String prefix) {
        Path dir = resolve(prefix.endsWith("/") ? prefix.substring(0, prefix.length() - 1) : prefix);
        if (!Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
        } catch (IOException | UncheckedIOException e) {
            throw new ImageStorageException("Deleting local image files failed.");
        }
    }

    @Override
    public String publicUrl(String key) {
        return publicBase + "/" + key;
    }

    private Path resolve(String key) {
        Path p = root.resolve(key).normalize();
        if (key.isBlank() || !p.startsWith(root) || p.equals(root)) {
            throw new ImageStorageException("The image key is not valid.");
        }
        return p;
    }
}
