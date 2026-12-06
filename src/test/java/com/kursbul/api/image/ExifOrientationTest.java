package com.kursbul.api.image;

import static org.assertj.core.api.Assertions.assertThat;

import com.kursbul.api.support.TestImages;
import com.kursbul.api.util.image.ExifOrientation;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** The EXIF reader is written by hand, so it is tested with good, odd and hostile input: it must never throw. */
class ExifOrientationTest {

    @Test
    void readsTheOrientationOfALittleEndianBlock() {
        for (int o = 1; o <= 8; o++) {
            assertThat(ExifOrientation.read(TestImages.jpegWithExif(TestImages.quadrants(32, 32), o))).isEqualTo(o);
        }
    }

    @Test
    void aPictureWithoutExifIsUpright() {
        assertThat(ExifOrientation.read(TestImages.jpeg(TestImages.quadrants(32, 32)))).isEqualTo(1);
        assertThat(ExifOrientation.read(new byte[0])).isEqualTo(1);
        assertThat(ExifOrientation.read(null)).isEqualTo(1);
        assertThat(ExifOrientation.read(TestImages.png(TestImages.quadrants(32, 32)))).isEqualTo(1);
    }

    @Test
    void anInvalidOrientationValueIsIgnored() {
        assertThat(ExifOrientation.read(TestImages.jpegWithExif(TestImages.quadrants(32, 32), 9))).isEqualTo(1);
        assertThat(ExifOrientation.read(TestImages.jpegWithExif(TestImages.quadrants(32, 32), 0))).isEqualTo(1);
    }

    @Test
    void everyTruncationOfAnExifPictureIsHandledWithoutAnException() {
        byte[] full = TestImages.jpegWithExif(TestImages.quadrants(32, 32), 6);
        for (int len = 0; len < 160; len++) {
            int result = ExifOrientation.read(Arrays.copyOf(full, len));
            assertThat(result).isBetween(1, 8);
        }
    }

    @Test
    void randomGarbageInsideTheBlockNeverThrows() {
        byte[] full = TestImages.jpegWithExif(TestImages.quadrants(32, 32), 6);
        java.util.Random random = new java.util.Random(42);
        for (int i = 0; i < 2_000; i++) {
            byte[] copy = full.clone();
            for (int k = 0; k < 4; k++) {
                copy[2 + random.nextInt(120)] = (byte) random.nextInt(256);
            }
            assertThat(ExifOrientation.read(copy)).isBetween(1, 8);
        }
    }
}
