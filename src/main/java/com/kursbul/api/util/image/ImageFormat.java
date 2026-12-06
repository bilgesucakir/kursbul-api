package com.kursbul.api.util.image;

/** The two upload formats (doc 25). Found by the first bytes of the file; the client's content type and file name are ignored. */
public enum ImageFormat {
    JPEG("image/jpeg", "jpg"),
    PNG("image/png", "png");

    private final String contentType;
    private final String extension;

    ImageFormat(String contentType, String extension) {
        this.contentType = contentType;
        this.extension = extension;
    }

    public String contentType() {
        return contentType;
    }

    /** File extension of the stored variants, without the dot. */
    public String extension() {
        return extension;
    }

    /** Magic bytes: JPEG starts with FF D8 FF, PNG with 89 50 4E 47 0D 0A 1A 0A. Null for anything else. */
    public static ImageFormat detect(byte[] data) {
        if (data == null) {
            return null;
        }
        if (data.length >= 3 && (data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8 && (data[2] & 0xFF) == 0xFF) {
            return JPEG;
        }
        if (data.length >= 8 && (data[0] & 0xFF) == 0x89 && data[1] == 'P' && data[2] == 'N' && data[3] == 'G'
                && data[4] == 0x0D && data[5] == 0x0A && data[6] == 0x1A && data[7] == 0x0A) {
            return PNG;
        }
        return null;
    }

    /** The format of a stored content type ({@code image/jpeg} or {@code image/png}). */
    public static ImageFormat ofContentType(String contentType) {
        for (ImageFormat f : values()) {
            if (f.contentType.equals(contentType)) {
                return f;
            }
        }
        throw new IllegalArgumentException("Unknown image content type");
    }
}
