package com.kursbul.api.util.image;

import java.util.List;

/**
 * The result of {@link ImageProcessor}: the re-encoded files of one upload, smallest first. {@code width} and
 * {@code height} are the pixel size of the largest file.
 */
public record ProcessedImage(ImageFormat format, List<Variant> variants, int width, int height) {

    /** One output file. {@code nominalWidth} is the name of the file ({@code <nominalWidth>.jpg}); the real width is never larger (no upscaling). */
    public record Variant(int nominalWidth, int width, int height, byte[] bytes) {
    }
}
