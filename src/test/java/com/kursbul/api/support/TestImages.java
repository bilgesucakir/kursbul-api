package com.kursbul.api.support;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import javax.imageio.ImageIO;

/** Builds small test pictures: JPEG and PNG bytes, with or without an EXIF block that holds an orientation and a GPS position. */
public final class TestImages {

    /** A text that sits inside the EXIF block of {@link #jpegWithExif}; it must never appear in a processed picture. */
    public static final String EXIF_MARKER = "SECRET-GPS-MARKER";

    public static final Color RED = new Color(230, 20, 20);
    public static final Color GREEN = new Color(20, 200, 20);
    public static final Color BLUE = new Color(20, 20, 230);
    public static final Color YELLOW = new Color(240, 240, 20);

    private TestImages() {
    }

    /** Four quadrants: top left red, top right green, bottom left blue, bottom right yellow. Sides should be multiples of 16. */
    public static BufferedImage quadrants(int w, int h) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(RED);
        g.fillRect(0, 0, w / 2, h / 2);
        g.setColor(GREEN);
        g.fillRect(w / 2, 0, w - w / 2, h / 2);
        g.setColor(BLUE);
        g.fillRect(0, h / 2, w / 2, h - h / 2);
        g.setColor(YELLOW);
        g.fillRect(w / 2, h / 2, w - w / 2, h - h / 2);
        g.dispose();
        return img;
    }

    public static BufferedImage solid(int w, int h, Color c) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(c);
        g.fillRect(0, 0, w, h);
        g.dispose();
        return img;
    }

    /** A picture with a transparent left half (alpha 0) and an opaque red right half. */
    public static BufferedImage halfTransparent(int w, int h) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setColor(RED);
        g.fillRect(w / 2, 0, w - w / 2, h);
        g.dispose();
        return img;
    }

    public static byte[] jpeg(BufferedImage img) {
        return write(img, "jpeg");
    }

    public static byte[] png(BufferedImage img) {
        return write(img, "png");
    }

    /** A small valid JPEG (the usual upload in the API tests). */
    public static byte[] smallJpeg() {
        return jpeg(quadrants(64, 32));
    }

    private static byte[] write(BufferedImage img, String format) {
        try {
            BufferedImage toWrite = img;
            if (format.equals("jpeg") && img.getColorModel().hasAlpha()) {
                toWrite = new BufferedImage(img.getWidth(), img.getHeight(), BufferedImage.TYPE_INT_RGB);
                Graphics2D g = toWrite.createGraphics();
                g.drawImage(img, 0, 0, Color.WHITE, null);
                g.dispose();
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(toWrite, format, out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public static BufferedImage read(byte[] bytes) {
        try {
            return ImageIO.read(new ByteArrayInputStream(bytes));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * The JPEG with an APP1 "Exif" segment (little endian TIFF) right after the start marker. IFD0 holds the orientation and a pointer to
     * a GPS IFD with a latitude reference, a latitude, and the marker text as the (made up) GPS area information.
     */
    public static byte[] jpegWithExif(BufferedImage img, int orientation) {
        byte[] jpeg = jpeg(img);
        byte[] tiff = tiff(orientation);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0xFF);
        out.write(0xD8);
        out.write(0xFF);
        out.write(0xE1);
        int length = 2 + 6 + tiff.length;
        out.write(length >> 8);
        out.write(length & 0xFF);
        out.writeBytes("Exif\0\0".getBytes(StandardCharsets.ISO_8859_1));
        out.writeBytes(tiff);
        out.write(jpeg, 2, jpeg.length - 2);
        return out.toByteArray();
    }

    private static byte[] tiff(int orientation) {
        byte[] marker = (EXIF_MARKER + "\0").getBytes(StandardCharsets.US_ASCII);
        ByteBuffer b = ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte) 'I').put((byte) 'I').putShort((short) 42).putInt(8);
        // IFD0 at 8: two entries (orientation, GPS pointer), 2 + 24 + 4 = 30 bytes, the GPS IFD follows at 38.
        b.putShort((short) 2);
        b.putShort((short) 0x0112).putShort((short) 3).putInt(1).putShort((short) orientation).putShort((short) 0);
        b.putShort((short) 0x8825).putShort((short) 4).putInt(1).putInt(38);
        b.putInt(0);
        // GPS IFD at 38: three entries (latitude ref, latitude, area information), 2 + 36 + 4 = 42 bytes, data follows at 80.
        b.putShort((short) 3);
        b.putShort((short) 0x0001).putShort((short) 2).putInt(2).put((byte) 'N').put((byte) 0).putShort((short) 0);
        b.putShort((short) 0x0002).putShort((short) 5).putInt(3).putInt(80);
        b.putShort((short) 0x001C).putShort((short) 7).putInt(marker.length).putInt(80 + 24);
        b.putInt(0);
        // Data at 80: latitude as 3 rationals (41 deg 0 min 0.5 s), then the marker text.
        b.putInt(41).putInt(1).putInt(0).putInt(1).putInt(5).putInt(10);
        b.put(marker);
        byte[] out = new byte[b.position()];
        b.flip();
        b.get(out);
        return out;
    }

    /** True when a JPEG has an APP1 segment (EXIF or XMP) anywhere before the image data. */
    public static boolean hasApp1(byte[] jpeg) {
        int pos = 2;
        while (pos + 4 <= jpeg.length) {
            if ((jpeg[pos] & 0xFF) != 0xFF) {
                return false;
            }
            int marker = jpeg[pos + 1] & 0xFF;
            if (marker == 0xDA || marker == 0xD9) {
                return false;
            }
            if (marker == 0xE1) {
                return true;
            }
            int len = ((jpeg[pos + 2] & 0xFF) << 8) | (jpeg[pos + 3] & 0xFF);
            pos += 2 + len;
        }
        return false;
    }

    public static boolean contains(byte[] haystack, String needle) {
        byte[] n = needle.getBytes(StandardCharsets.ISO_8859_1);
        outer:
        for (int i = 0; i + n.length <= haystack.length; i++) {
            for (int j = 0; j < n.length; j++) {
                if (haystack[i + j] != n[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }

    /** Which of the four quadrant colours a pixel is closest to. */
    public static Color nearest(int rgb) {
        Color[] all = {RED, GREEN, BLUE, YELLOW};
        Color best = all[0];
        long bestDistance = Long.MAX_VALUE;
        for (Color c : all) {
            long dr = ((rgb >> 16) & 0xFF) - c.getRed();
            long dg = ((rgb >> 8) & 0xFF) - c.getGreen();
            long db = (rgb & 0xFF) - c.getBlue();
            long d = dr * dr + dg * dg + db * db;
            if (d < bestDistance) {
                bestDistance = d;
                best = c;
            }
        }
        return best;
    }
}
