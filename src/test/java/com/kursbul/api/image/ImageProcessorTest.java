package com.kursbul.api.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.kursbul.api.exception.ApiException;
import com.kursbul.api.support.TestImages;
import com.kursbul.api.util.image.ImageFormat;
import com.kursbul.api.util.image.ImageProcessor;
import com.kursbul.api.util.image.ProcessedImage;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The picture pipeline (doc 25), without Spring: format by magic bytes, size limits before decoding, EXIF orientation, metadata
 * (EXIF with a GPS position) gone, sizes, no upscaling, transparency.
 */
class ImageProcessorTest {

    private static final long MAX_PIXELS = 40_000_000L;
    private static final int MAX_SIDE = 10_000;

    private static ProcessedImage photo(byte[] data) {
        return ImageProcessor.process(data, false, MAX_PIXELS, MAX_SIDE);
    }

    private static ProcessedImage logo(byte[] data) {
        return ImageProcessor.process(data, true, MAX_PIXELS, MAX_SIDE);
    }

    private static ApiException refused(byte[] data, boolean logo) {
        Throwable t = null;
        try {
            ImageProcessor.process(data, logo, MAX_PIXELS, MAX_SIDE);
        } catch (ApiException e) {
            return e;
        }
        throw new AssertionError("expected a refusal, got " + t);
    }

    // ---------------------------------------------------------------- format by magic bytes

    @Test
    void theFormatComesFromTheFirstBytesOnly() {
        assertThat(ImageFormat.detect(TestImages.jpeg(TestImages.quadrants(32, 32)))).isEqualTo(ImageFormat.JPEG);
        assertThat(ImageFormat.detect(TestImages.png(TestImages.quadrants(32, 32)))).isEqualTo(ImageFormat.PNG);
        assertThat(ImageFormat.detect("GIF89a....".getBytes(StandardCharsets.US_ASCII))).isNull();
        assertThat(ImageFormat.detect("<svg xmlns='http://www.w3.org/2000/svg'/>".getBytes(StandardCharsets.UTF_8))).isNull();
        assertThat(ImageFormat.detect("%PDF-1.7".getBytes(StandardCharsets.US_ASCII))).isNull();
        assertThat(ImageFormat.detect(new byte[0])).isNull();
        assertThat(ImageFormat.detect(null)).isNull();
        assertThat(ImageFormat.detect(new byte[] {(byte) 0xFF, (byte) 0xD8})).isNull(); // too short to be a JPEG
    }

    @Test
    void notJpegOrPngIs415EvenWhenItLooksLikeAPicture() {
        for (byte[] data : List.of("GIF89a\u0001\u0000\u0001\u0000".getBytes(StandardCharsets.ISO_8859_1),
                "<svg xmlns='http://www.w3.org/2000/svg'><script>alert(1)</script></svg>".getBytes(StandardCharsets.UTF_8),
                "BM......".getBytes(StandardCharsets.ISO_8859_1), "RIFF....WEBPVP8 ".getBytes(StandardCharsets.ISO_8859_1),
                "just some text".getBytes(StandardCharsets.UTF_8), new byte[0])) {
            ApiException e = refused(data, false);
            assertThat(e.getStatus().value()).isEqualTo(415);
            assertThat(e.getCode()).isEqualTo("UNSUPPORTED_IMAGE_TYPE");
        }
    }

    @Test
    void aPngIsAcceptedWhateverItIsCalled() {
        // The file name and content type of the client are never looked at: only bytes reach the processor.
        ProcessedImage out = photo(TestImages.png(TestImages.quadrants(64, 32)));
        assertThat(out.format()).isEqualTo(ImageFormat.JPEG);
    }

    @Test
    void validMagicBytesWithBrokenContentIs400() {
        byte[] data = TestImages.jpeg(TestImages.quadrants(64, 64));
        byte[] cut = java.util.Arrays.copyOf(data, 40);
        ApiException e = refused(cut, false);
        assertThat(e.getStatus().value()).isEqualTo(400);
        assertThat(e.getCode()).isEqualTo("INVALID_IMAGE");
        byte[] fake = new byte[200];
        fake[0] = (byte) 0xFF;
        fake[1] = (byte) 0xD8;
        fake[2] = (byte) 0xFF;
        assertThat(refused(fake, false).getCode()).isEqualTo("INVALID_IMAGE");
    }

    // ---------------------------------------------------------------- decompression bombs

    @Test
    void aSideOverTenThousandIsRefusedBeforeDecoding() {
        // 11000 x 1 bits: a few hundred bytes as a PNG, but a side over the limit.
        BufferedImage wide = new BufferedImage(11_000, 1, BufferedImage.TYPE_BYTE_BINARY);
        byte[] png = TestImages.png(wide);
        assertThat(png.length).isLessThan(2_000);
        ApiException e = refused(png, false);
        assertThat(e.getStatus().value()).isEqualTo(400);
        assertThat(e.getCode()).isEqualTo("IMAGE_TOO_LARGE");
    }

    @Test
    void moreThanFortyMegapixelsIsRefusedBeforeDecoding() {
        // 7000 x 6000 = 42 megapixels, 1 bit each: a small file that would need 126 MB as RGB.
        BufferedImage big = new BufferedImage(7_000, 6_000, BufferedImage.TYPE_BYTE_BINARY);
        byte[] png = TestImages.png(big);
        assertThat(png.length).isLessThan(200_000);
        ApiException e = refused(png, false);
        assertThat(e.getStatus().value()).isEqualTo(400);
        assertThat(e.getCode()).isEqualTo("IMAGE_TOO_LARGE");
        // Just under the limit is fine (checked with a smaller limit, so the test stays light).
        byte[] ok = TestImages.png(new BufferedImage(1_000, 900, BufferedImage.TYPE_BYTE_BINARY));
        assertThat(ImageProcessor.process(ok, false, 900_000L, 1_000).width()).isEqualTo(1_000);
        assertThatThrownBy(() -> ImageProcessor.process(ok, false, 899_999L, 1_000)).isInstanceOf(ApiException.class);
    }

    // ---------------------------------------------------------------- sizes

    @Test
    void aBigPhotoGetsThreeSizesOfTheRightWidthAndRatio() {
        ProcessedImage out = photo(TestImages.jpeg(TestImages.quadrants(2_000, 1_000)));
        assertThat(out.format()).isEqualTo(ImageFormat.JPEG);
        assertThat(out.variants()).extracting(ProcessedImage.Variant::nominalWidth).containsExactly(320, 800, 1_600);
        assertThat(out.variants()).extracting(ProcessedImage.Variant::width).containsExactly(320, 800, 1_600);
        assertThat(out.variants()).extracting(ProcessedImage.Variant::height).containsExactly(160, 400, 800);
        assertThat(out.width()).isEqualTo(1_600);
        assertThat(out.height()).isEqualTo(800);
        for (ProcessedImage.Variant v : out.variants()) {
            BufferedImage decoded = TestImages.read(v.bytes());
            assertThat(decoded.getWidth()).isEqualTo(v.width());
            assertThat(decoded.getHeight()).isEqualTo(v.height());
        }
    }

    @Test
    void aSmallPictureIsNeverEnlarged() {
        ProcessedImage out = photo(TestImages.jpeg(TestImages.quadrants(500, 250)));
        assertThat(out.variants()).extracting(ProcessedImage.Variant::nominalWidth).containsExactly(320, 800, 1_600);
        assertThat(out.variants()).extracting(ProcessedImage.Variant::width).containsExactly(320, 500, 500);
        assertThat(out.variants()).extracting(ProcessedImage.Variant::height).containsExactly(160, 250, 250);
        assertThat(out.width()).isEqualTo(500);
        ProcessedImage tiny = photo(TestImages.jpeg(TestImages.quadrants(64, 32)));
        assertThat(tiny.variants()).extracting(ProcessedImage.Variant::width).containsExactly(64, 64, 64);
    }

    @Test
    void aLogoHasItsOwnSizes() {
        ProcessedImage out = logo(TestImages.png(TestImages.quadrants(1_000, 600)));
        assertThat(out.variants()).extracting(ProcessedImage.Variant::nominalWidth).containsExactly(128, 256, 512);
        assertThat(out.variants()).extracting(ProcessedImage.Variant::width).containsExactly(128, 256, 512);
        assertThat(out.variants()).extracting(ProcessedImage.Variant::height).containsExactly(128, 256, 512); // square
        assertThat(out.format()).isEqualTo(ImageFormat.JPEG); // no transparency: JPEG is smaller
    }

    @Test
    void aWideLogoLosesItsSidesAndATallOneItsTopAndBottom() {
        // 1000 x 600 -> the middle 600 x 600: still the four quadrants, each a quarter of the square
        BufferedImage wide = TestImages.read(logo(TestImages.png(TestImages.quadrants(1_000, 600))).variants().get(2).bytes());
        assertThat(wide.getWidth()).isEqualTo(wide.getHeight());
        assertThat(TestImages.nearest(wide.getRGB(4, 4))).isEqualTo(TestImages.RED);
        assertThat(TestImages.nearest(wide.getRGB(wide.getWidth() - 5, 4))).isEqualTo(TestImages.GREEN);
        // 320 x 640 (smaller than 512: never enlarged) -> 320 x 320 from the middle
        ProcessedImage tall = logo(TestImages.png(TestImages.quadrants(320, 640)));
        assertThat(tall.variants()).extracting(ProcessedImage.Variant::width).containsExactly(128, 256, 320);
        assertThat(tall.variants()).extracting(ProcessedImage.Variant::height).containsExactly(128, 256, 320);
        BufferedImage t = TestImages.read(tall.variants().get(2).bytes());
        assertThat(TestImages.nearest(t.getRGB(4, 4))).isEqualTo(TestImages.RED);
        assertThat(TestImages.nearest(t.getRGB(4, t.getHeight() - 5))).isEqualTo(TestImages.BLUE);
    }

    @Test
    void aPhotoKeepsItsShape() {
        ProcessedImage out = photo(TestImages.png(TestImages.quadrants(1_600, 800)));
        assertThat(out.width()).isEqualTo(1_600);
        assertThat(out.height()).isEqualTo(800);
    }

    // ---------------------------------------------------------------- transparency

    @Test
    void aLogoWithTransparencyStaysAPngWithTransparency() {
        ProcessedImage out = logo(TestImages.png(TestImages.halfTransparent(600, 300)));
        assertThat(out.format()).isEqualTo(ImageFormat.PNG);
        // cut to the middle 300 x 300 (never enlarged); its left half is still the transparent one
        assertThat(out.variants()).extracting(ProcessedImage.Variant::width).containsExactly(128, 256, 300);
        for (ProcessedImage.Variant v : out.variants()) {
            BufferedImage decoded = TestImages.read(v.bytes());
            assertThat(decoded.getColorModel().hasAlpha()).isTrue();
            assertThat(decoded.getRGB(2, decoded.getHeight() / 2) >>> 24).as("left half is transparent").isZero();
            int right = decoded.getRGB(decoded.getWidth() - 3, decoded.getHeight() / 2);
            assertThat(right >>> 24).as("right half is opaque").isEqualTo(255);
            assertThat(TestImages.nearest(right)).isEqualTo(TestImages.RED);
        }
    }

    @Test
    void aPhotoWithTransparencyIsFlattenedOnWhiteAsJpeg() {
        ProcessedImage out = photo(TestImages.png(TestImages.halfTransparent(640, 320)));
        assertThat(out.format()).isEqualTo(ImageFormat.JPEG);
        BufferedImage decoded = TestImages.read(out.variants().get(0).bytes());
        assertThat(decoded.getColorModel().hasAlpha()).isFalse();
        Color left = new Color(decoded.getRGB(4, decoded.getHeight() / 2));
        assertThat(left.getRed()).isGreaterThan(240);
        assertThat(left.getGreen()).isGreaterThan(240);
        assertThat(left.getBlue()).isGreaterThan(240);
    }

    // ---------------------------------------------------------------- metadata and orientation

    @Test
    void exifWithAGpsPositionIsGoneAfterReEncoding() {
        byte[] original = TestImages.jpegWithExif(TestImages.quadrants(64, 32), 1);
        assertThat(TestImages.hasApp1(original)).as("the test picture really has an EXIF segment").isTrue();
        assertThat(TestImages.contains(original, TestImages.EXIF_MARKER)).isTrue();
        assertThat(TestImages.contains(original, "Exif")).isTrue();

        ProcessedImage out = photo(original);
        for (ProcessedImage.Variant v : out.variants()) {
            assertThat(TestImages.hasApp1(v.bytes())).as("no APP1 segment at all").isFalse();
            assertThat(TestImages.contains(v.bytes(), "Exif")).isFalse();
            assertThat(TestImages.contains(v.bytes(), TestImages.EXIF_MARKER)).isFalse();
            assertThat(TestImages.contains(v.bytes(), "http://ns.adobe.com")).isFalse();
            assertThat(TestImages.read(v.bytes())).isNotNull();
        }
    }

    @Test
    void aPngKeepsNoTextOrExifChunks() {
        ProcessedImage out = logo(TestImages.png(TestImages.halfTransparent(300, 300)));
        for (ProcessedImage.Variant v : out.variants()) {
            for (String chunk : List.of("tEXt", "iTXt", "zTXt", "eXIf")) {
                assertThat(TestImages.contains(v.bytes(), chunk)).as(chunk).isFalse();
            }
        }
    }

    /**
     * The EXIF orientation as a picture: the source has red top left, green top right, blue bottom left, yellow bottom right (64 x 32).
     * Columns: orientation, then the colours at the top left, top right, bottom left and bottom right of the upright result.
     */
    @ParameterizedTest
    @CsvSource({
            "1, RED,    GREEN,  BLUE,   YELLOW",
            "2, GREEN,  RED,    YELLOW, BLUE",
            "3, YELLOW, BLUE,   GREEN,  RED",
            "4, BLUE,   YELLOW, RED,    GREEN",
            "5, RED,    BLUE,   GREEN,  YELLOW",
            "6, BLUE,   RED,    YELLOW, GREEN",
            "7, YELLOW, GREEN,  BLUE,   RED",
            "8, GREEN,  YELLOW, RED,    BLUE"})
    void theExifOrientationIsApplied(int orientation, String tl, String tr, String bl, String br) {
        ProcessedImage out = photo(TestImages.jpegWithExif(TestImages.quadrants(64, 32), orientation));
        boolean swapped = orientation >= 5;
        assertThat(out.width()).isEqualTo(swapped ? 32 : 64);
        assertThat(out.height()).isEqualTo(swapped ? 64 : 32);
        BufferedImage img = TestImages.read(out.variants().get(2).bytes());
        int w = img.getWidth();
        int h = img.getHeight();
        assertThat(TestImages.nearest(img.getRGB(w / 4, h / 4))).as("top left").isEqualTo(color(tl));
        assertThat(TestImages.nearest(img.getRGB(w * 3 / 4, h / 4))).as("top right").isEqualTo(color(tr));
        assertThat(TestImages.nearest(img.getRGB(w / 4, h * 3 / 4))).as("bottom left").isEqualTo(color(bl));
        assertThat(TestImages.nearest(img.getRGB(w * 3 / 4, h * 3 / 4))).as("bottom right").isEqualTo(color(br));
        assertThat(TestImages.hasApp1(out.variants().get(2).bytes())).isFalse();
    }

    @Test
    void aPhoneStylePhotoIsRotatedAndStrippedInOneGo() {
        // A portrait phone photo stored sideways (orientation 6) with a GPS position: upright and clean after processing.
        byte[] original = TestImages.jpegWithExif(TestImages.quadrants(96, 64), 6);
        ProcessedImage out = photo(original);
        assertThat(out.width()).isEqualTo(64);
        assertThat(out.height()).isEqualTo(96);
        for (ProcessedImage.Variant v : out.variants()) {
            assertThat(TestImages.hasApp1(v.bytes())).isFalse();
            assertThat(TestImages.contains(v.bytes(), TestImages.EXIF_MARKER)).isFalse();
        }
        BufferedImage img = TestImages.read(out.variants().get(0).bytes());
        assertThat(TestImages.nearest(img.getRGB(img.getWidth() / 4, img.getHeight() / 4))).isEqualTo(TestImages.BLUE); // rotated 90 degrees clockwise
    }

    private static Color color(String name) {
        return switch (name) {
            case "RED" -> TestImages.RED;
            case "GREEN" -> TestImages.GREEN;
            case "BLUE" -> TestImages.BLUE;
            default -> TestImages.YELLOW;
        };
    }
}
