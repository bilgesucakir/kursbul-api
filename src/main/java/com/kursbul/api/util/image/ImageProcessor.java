package com.kursbul.api.util.image;

import com.kursbul.api.exception.ApiException;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.List;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import org.springframework.http.HttpStatus;

/**
 * Turns an uploaded picture into the files we store (doc 25). Pure code, no Spring, no network.
 * <ol>
 *   <li>The format comes from the magic bytes (JPEG or PNG), never from the client's content type or file name: 415 {@code UNSUPPORTED_IMAGE_TYPE}.</li>
 *   <li>The dimensions are read with an {@link ImageReader} BEFORE decoding; more than the pixel limit or a side over the side
 *       limit is refused (decompression bomb): 400 {@code IMAGE_TOO_LARGE}.</li>
 *   <li>A JPEG's EXIF orientation is applied, so phone photos come out upright ({@link ExifOrientation}).</li>
 *   <li>The picture is re-encoded from the decoded pixels. This drops ALL metadata (EXIF, GPS position, camera, time, XMP, comments, ICC profile).</li>
 *   <li>Three widths, never enlarged: 320 / 800 / 1600 px (a logo: 128 / 256 / 512). JPEG quality 0.85. A logo with an alpha
 *       channel stays PNG; any other picture with transparency is flattened on white and saved as JPEG.</li>
 * </ol>
 */
public final class ImageProcessor {

    public static final int[] PHOTO_WIDTHS = {320, 800, 1600};
    public static final int[] LOGO_WIDTHS = {128, 256, 512};
    public static final float JPEG_QUALITY = 0.85f;

    static {
        ImageIO.setUseCache(false); // memory only: no temporary files
    }

    private ImageProcessor() {
    }

    /**
     * @param logo      true for a provider logo: cut to a square around its centre (owner 2026-12-23: a logo fills its square, no
     *                  empty sides), sizes 128 / 256 / 512, transparency kept as PNG
     * @param maxPixels most pixels (width x height) accepted before decoding
     * @param maxSide   longest side accepted before decoding
     */
    public static ProcessedImage process(byte[] data, boolean logo, long maxPixels, int maxSide) {
        ImageFormat format = ImageFormat.detect(data);
        if (format == null) {
            throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_IMAGE_TYPE", "Only JPEG and PNG pictures are accepted.");
        }
        BufferedImage decoded = decode(data, maxPixels, maxSide);
        int orientation = format == ImageFormat.JPEG ? ExifOrientation.read(data) : 1;

        boolean keepAlpha = logo && decoded.getColorModel().hasAlpha();
        ImageFormat out = keepAlpha ? ImageFormat.PNG : ImageFormat.JPEG;
        BufferedImage base = normalise(decoded, orientation, keepAlpha);
        if (logo) {
            base = centreSquare(base);
        }

        int[] widths = logo ? LOGO_WIDTHS : PHOTO_WIDTHS;
        ProcessedImage.Variant[] variants = new ProcessedImage.Variant[widths.length];
        BufferedImage source = base;
        byte[] lastBytes = null;
        int lastWidth = -1;
        for (int i = widths.length - 1; i >= 0; i--) { // largest first: every size is made from the one above it
            int w = Math.min(widths[i], base.getWidth()); // never enlarge
            int h = (int) Math.max(1, Math.round(base.getHeight() * (w / (double) base.getWidth())));
            if (w == lastWidth) {
                variants[i] = new ProcessedImage.Variant(widths[i], w, h, lastBytes); // same size again: same bytes
                continue;
            }
            BufferedImage scaled = w == base.getWidth() ? base : scale(source, w, h, keepAlpha);
            byte[] bytes = encode(scaled, out);
            variants[i] = new ProcessedImage.Variant(widths[i], scaled.getWidth(), scaled.getHeight(), bytes);
            source = scaled;
            lastBytes = bytes;
            lastWidth = w;
        }
        ProcessedImage.Variant largest = variants[variants.length - 1];
        return new ProcessedImage(out, List.of(variants), largest.width(), largest.height());
    }

    /** The largest square around the centre: a wide picture loses its left and right edges, a tall one its top and bottom. */
    static BufferedImage centreSquare(BufferedImage src) {
        int w = src.getWidth();
        int h = src.getHeight();
        if (w == h) {
            return src;
        }
        int side = Math.min(w, h);
        BufferedImage out = new BufferedImage(side, side, src.getType());
        Graphics2D g = out.createGraphics();
        g.drawImage(src, -(w - side) / 2, -(h - side) / 2, null);
        g.dispose();
        return out;
    }

    // ---------------------------------------------------------------- decode

    private static BufferedImage decode(byte[] data, long maxPixels, int maxSide) {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                throw invalid();
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                int w = reader.getWidth(0);
                int h = reader.getHeight(0);
                if (w < 1 || h < 1) {
                    throw invalid();
                }
                if (w > maxSide || h > maxSide || (long) w * h > maxPixels) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "IMAGE_TOO_LARGE",
                            "The picture has too many pixels. The most is " + maxPixels / 1_000_000 + " megapixels and " + maxSide + " pixels on a side.");
                }
                return reader.read(0);
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException e) {
            if (e instanceof ApiException api) {
                throw api;
            }
            throw invalid(); // never echo the library's message
        }
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_IMAGE", "The file could not be read as a picture.");
    }

    // ---------------------------------------------------------------- orientation, colour model

    /**
     * Draws the picture upright onto a new RGB image (white background) or, for a logo with transparency, an ARGB image.
     * The EXIF orientation is applied by the transform; the output is always a fresh image, so nothing of the source survives.
     */
    static BufferedImage normalise(BufferedImage src, int orientation, boolean keepAlpha) {
        int w = src.getWidth();
        int h = src.getHeight();
        boolean swap = orientation >= 5;
        BufferedImage out = new BufferedImage(swap ? h : w, swap ? w : h, keepAlpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            if (!keepAlpha) {
                g.setColor(java.awt.Color.WHITE);
                g.fillRect(0, 0, out.getWidth(), out.getHeight());
            }
            g.drawImage(src, transform(orientation, w, h), null);
        } finally {
            g.dispose();
        }
        return out;
    }

    /** The EXIF orientation as a pixel mapping (source size w x h). */
    static AffineTransform transform(int orientation, int w, int h) {
        return switch (orientation) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, w, 0);   // mirror left-right
            case 3 -> new AffineTransform(-1, 0, 0, -1, w, h);  // rotate 180
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, h);   // mirror top-bottom
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);    // transpose
            case 6 -> new AffineTransform(0, 1, -1, 0, h, 0);   // rotate 90 clockwise
            case 7 -> new AffineTransform(0, -1, -1, 0, h, w);  // transverse
            case 8 -> new AffineTransform(0, -1, 1, 0, 0, w);   // rotate 90 counter-clockwise
            default -> new AffineTransform();
        };
    }

    // ---------------------------------------------------------------- scale, encode

    /** Halves while the target is less than half the source (keeps the quality of an area average), then one smooth step. */
    private static BufferedImage scale(BufferedImage src, int w, int h, boolean alpha) {
        BufferedImage cur = src;
        while (cur.getWidth() / 2 >= w && cur.getHeight() / 2 >= h) {
            cur = step(cur, cur.getWidth() / 2, cur.getHeight() / 2, alpha, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        }
        return step(cur, w, h, alpha, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
    }

    private static BufferedImage step(BufferedImage src, int w, int h, boolean alpha, Object interpolation) {
        BufferedImage out = new BufferedImage(w, h, alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, interpolation);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(src, 0, 0, w, h, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    /** JPEG at quality 0.85 or PNG. No metadata object is passed, so the writer adds none (no EXIF, no text chunks). */
    private static byte[] encode(BufferedImage img, ImageFormat format) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageWriter writer = ImageIO.getImageWritersByFormatName(format == ImageFormat.JPEG ? "jpeg" : "png").next();
        try (ImageOutputStream out = ImageIO.createImageOutputStream(bytes)) {
            writer.setOutput(out);
            ImageWriteParam param = writer.getDefaultWriteParam();
            if (format == ImageFormat.JPEG) {
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(JPEG_QUALITY);
            }
            writer.write(null, new IIOImage(img, null, null), param);
        } catch (IOException e) {
            throw invalid();
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }

}
