package com.kursbul.api.stats;

import static org.assertj.core.api.Assertions.assertThat;

import com.kursbul.api.dto.stats.PrivateBucket;
import com.kursbul.api.dto.stats.PrivateCount;
import com.kursbul.api.util.stats.StatsPrivacy;
import com.kursbul.api.util.stats.StatsPrivacy.Band;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The minimum group size rules in isolation (doc 22, "Privacy"): no number of 1 to 4 is ever returned, and nothing is derivable by subtraction. */
class StatsPrivacyTest {

    private static List<Band> bands(long... counts) {
        Band[] out = new Band[counts.length];
        for (int i = 0; i < counts.length; i++) {
            out[i] = new Band(i * 10, i * 10 + 9, counts[i]);
        }
        return List.of(out);
    }

    @Test
    void singleNumbersUnderFiveAreHiddenButZeroIsShown() {
        assertThat(StatsPrivacy.single(0)).isEqualTo(PrivateCount.of(0));
        assertThat(StatsPrivacy.single(1)).isEqualTo(PrivateCount.hidden());
        assertThat(StatsPrivacy.single(4)).isEqualTo(PrivateCount.hidden());
        assertThat(StatsPrivacy.single(5)).isEqualTo(PrivateCount.of(5));
    }

    @Test
    void smallRangesAreMergedWithTheirNeighbourAndTheSumIsKept() {
        // 3 + 9 -> one bucket, 2 + 5 -> one bucket: no bucket under 5, total 19 kept.
        List<PrivateBucket> out = StatsPrivacy.mergeSmall(bands(3, 9, 2, 5));
        assertThat(out).extracting(PrivateBucket::count).containsExactly(12L, 7L);
        assertThat(out).extracting(PrivateBucket::from).containsExactly(0, 20);
        assertThat(out).extracting(PrivateBucket::to).containsExactly(19, 39);
        assertThat(out).allMatch(b -> !b.suppressed());
    }

    @Test
    void aSmallRestAtTheEndJoinsTheLastBucketAndEmptyRangesAreLeftOut() {
        List<PrivateBucket> out = StatsPrivacy.mergeSmall(bands(0, 6, 0, 0, 2));
        assertThat(out).hasSize(1);
        assertThat(out.get(0).count()).isEqualTo(8L);
        assertThat(out.get(0).from()).isEqualTo(10);
        assertThat(out.get(0).to()).isEqualTo(49);
    }

    @Test
    void aWholeGroupUnderFiveIsOneSuppressedBucketAndNobodyIsNothing() {
        List<PrivateBucket> out = StatsPrivacy.mergeSmall(bands(0, 2, 1, 0));
        assertThat(out).hasSize(1);
        assertThat(out.get(0).suppressed()).isTrue();
        assertThat(out.get(0).count()).isNull();
        assertThat(StatsPrivacy.mergeSmall(bands(0, 0))).isEmpty();
    }

    @Test
    void everyMergedBucketIsAtLeastFiveForManyShapes() {
        long[][] shapes = {{1, 1, 1, 1, 1}, {4, 4, 4}, {5, 1, 5, 1}, {1, 20, 1}, {2, 3, 0, 0, 0, 0, 7}, {100, 1, 1, 1, 1, 1}};
        for (long[] shape : shapes) {
            List<PrivateBucket> out = StatsPrivacy.mergeSmall(bands(shape));
            long total = 0;
            for (long v : shape) {
                total += v;
            }
            assertThat(out).allMatch(b -> b.suppressed() || b.count() >= 5);
            assertThat(out.stream().filter(b -> !b.suppressed()).mapToLong(PrivateBucket::count).sum()).isIn(total, 0L);
        }
    }

    @Test
    void oneHiddenCategoryHidesTheSmallestOtherOneSoItIsNotTotalMinusTheRest() {
        // Male 3, female 40: both hidden. Otherwise female 40 and a known total of 43 would give male = 3.
        assertThat(StatsPrivacy.suppressCategories(3, 40)).containsExactly(PrivateCount.hidden(), PrivateCount.hidden());
        // Three categories, one small: the small one and the smallest other are hidden.
        assertThat(StatsPrivacy.suppressCategories(2, 30, 10)).containsExactly(PrivateCount.hidden(), PrivateCount.of(30), PrivateCount.hidden());
        // Nothing small: shown. Zero is not a small group.
        assertThat(StatsPrivacy.suppressCategories(0, 40)).containsExactly(PrivateCount.of(0), PrivateCount.of(40));
        assertThat(StatsPrivacy.suppressCategories(7, 9)).containsExactly(PrivateCount.of(7), PrivateCount.of(9));
        // Two small: both hidden, nothing else is.
        assertThat(StatsPrivacy.suppressCategories(2, 3, 50)).containsExactly(PrivateCount.hidden(), PrivateCount.hidden(), PrivateCount.of(50));
    }
}
