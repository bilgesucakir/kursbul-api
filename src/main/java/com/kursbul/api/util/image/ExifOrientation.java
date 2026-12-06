package com.kursbul.api.util.image;

/**
 * Reads the EXIF orientation tag of a JPEG (doc 25) with no library: finds the APP1 "Exif" segment, walks the TIFF header
 * and the first IFD, and returns tag 0x0112. Every offset is bounds checked, so a broken or hostile file gives 1 (upright),
 * never an exception. Nothing else of the EXIF data (GPS, camera, time) is read, copied or kept.
 */
public final class ExifOrientation {

    private ExifOrientation() {
    }

    /** 1 = upright (also the answer for "no EXIF" and for anything unreadable); 2 to 8 as in the EXIF specification. */
    public static int read(byte[] jpeg) {
        if (jpeg == null || jpeg.length < 4 || u8(jpeg, 0) != 0xFF || u8(jpeg, 1) != 0xD8) {
            return 1;
        }
        int pos = 2;
        while (pos + 4 <= jpeg.length) {
            if (u8(jpeg, pos) != 0xFF) {
                return 1; // not a marker: the structure is broken
            }
            int marker = u8(jpeg, pos + 1);
            if (marker == 0xFF) {
                pos++; // fill byte
                continue;
            }
            if (marker == 0xD8 || marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) {
                pos += 2; // markers without a length
                continue;
            }
            if (marker == 0xDA || marker == 0xD9) {
                return 1; // image data starts: no EXIF before it
            }
            int length = (u8(jpeg, pos + 2) << 8) | u8(jpeg, pos + 3);
            if (length < 2 || pos + 2 + length > jpeg.length) {
                return 1;
            }
            if (marker == 0xE1 && length >= 8 && isExifHeader(jpeg, pos + 4)) {
                return fromTiff(jpeg, pos + 10, pos + 2 + length);
            }
            pos += 2 + length;
        }
        return 1;
    }

    private static boolean isExifHeader(byte[] d, int p) {
        return d[p] == 'E' && d[p + 1] == 'x' && d[p + 2] == 'i' && d[p + 3] == 'f' && d[p + 4] == 0 && d[p + 5] == 0;
    }

    /** {@code start} is the first byte of the TIFF header, {@code end} the first byte after the segment. */
    private static int fromTiff(byte[] d, int start, int end) {
        if (end - start < 8) {
            return 1;
        }
        boolean little;
        if (d[start] == 'I' && d[start + 1] == 'I') {
            little = true;
        } else if (d[start] == 'M' && d[start + 1] == 'M') {
            little = false;
        } else {
            return 1;
        }
        if (u16(d, start + 2, little) != 42) {
            return 1;
        }
        long ifd = u32(d, start + 4, little);
        if (ifd < 8 || start + ifd + 2 > end) {
            return 1;
        }
        int entries = u16(d, (int) (start + ifd), little);
        for (int i = 0; i < entries; i++) {
            long entry = start + ifd + 2 + 12L * i;
            if (entry + 12 > end) {
                return 1;
            }
            int e = (int) entry;
            if (u16(d, e, little) == 0x0112) {
                int type = u16(d, e + 2, little);
                long count = u32(d, e + 4, little);
                if (type != 3 || count != 1) {
                    return 1;
                }
                int value = u16(d, e + 8, little);
                return value >= 1 && value <= 8 ? value : 1;
            }
        }
        return 1;
    }

    private static int u8(byte[] d, int p) {
        return d[p] & 0xFF;
    }

    private static int u16(byte[] d, int p, boolean little) {
        return little ? u8(d, p) | (u8(d, p + 1) << 8) : (u8(d, p) << 8) | u8(d, p + 1);
    }

    private static long u32(byte[] d, int p, boolean little) {
        long a = u16(d, p, little);
        long b = u16(d, p + 2, little);
        return little ? a | (b << 16) : (a << 16) | b;
    }
}
