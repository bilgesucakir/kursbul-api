package com.kursbul.api.support;

import com.kursbul.api.client.ImageStorage;
import com.kursbul.api.client.ImageStorageException;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/** Image storage for tests: files in a map, no network, no disk. Can be switched off or told to fail. */
public class InMemoryImageStorage implements ImageStorage {

    public static final String PUBLIC_BASE = "https://images.test.example";

    private final Map<String, byte[]> files = new ConcurrentHashMap<>();
    private final Map<String, String> contentTypes = new ConcurrentHashMap<>();
    public volatile boolean available = true;
    public volatile boolean failPuts;
    public volatile boolean failDeletes;
    /** Fails the Nth put of the next upload (1-based), to leave a half-written upload behind. 0 = off. */
    public volatile int failOnPutNumber;
    private volatile int putCounter;

    public void reset() {
        files.clear();
        contentTypes.clear();
        available = true;
        failPuts = false;
        failDeletes = false;
        failOnPutNumber = 0;
        putCounter = 0;
    }

    @Override
    public boolean isAvailable() {
        return available;
    }

    @Override
    public void put(String key, byte[] bytes, String contentType) {
        putCounter++;
        if (failPuts || (failOnPutNumber > 0 && putCounter == failOnPutNumber)) {
            throw new ImageStorageException("stub is down");
        }
        files.put(key, bytes.clone());
        contentTypes.put(key, contentType);
    }

    @Override
    public void deleteByPrefix(String prefix) {
        if (failDeletes) {
            throw new ImageStorageException("stub is down");
        }
        files.keySet().removeIf(k -> k.startsWith(prefix));
        contentTypes.keySet().removeIf(k -> k.startsWith(prefix));
    }

    @Override
    public String publicUrl(String key) {
        return PUBLIC_BASE + "/" + key;
    }

    public byte[] file(String key) {
        return files.get(key);
    }

    public String contentType(String key) {
        return contentTypes.get(key);
    }

    public int fileCount() {
        return files.size();
    }

    public List<String> keys() {
        return List.copyOf(new TreeMap<>(files).keySet());
    }

    public boolean has(String key) {
        return files.containsKey(key);
    }

    /** The key of a public URL of this storage (after {@link #PUBLIC_BASE} and a slash). */
    public static String keyOf(String url) {
        return url.substring(PUBLIC_BASE.length() + 1);
    }
}
