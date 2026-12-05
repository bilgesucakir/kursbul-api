package com.kursbul.api.search;

import static org.assertj.core.api.Assertions.assertThat;

import com.kursbul.api.support.PostgisTestBase;
import com.kursbul.api.util.Text;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** The Java folding (Text.fold) and the SQL function fold_tr (V11) must give the same result, or text search would miss. */
class FoldTest extends PostgisTestBase {

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void javaAndSqlFoldingAgree() {
        List<String> samples = List.of("KİŞİSEL", "kişisel", "Kisisel", "ISPARTA", "ıspanak", "Şişli Çocuk Ğ Ü Ö", "ÇOCUK ŞĞÜÖİI",
                "ağırlık antrenmanı", "Âlim Îmam Ûstat", "Piyano 101 - Beginner", "x_y%z", "");
        for (String s : samples) {
            String sql = jdbc.queryForObject("select fold_tr(?)", String.class, s);
            assertThat(Text.fold(s)).as(s).isEqualTo(sql);
        }
        assertThat(Text.fold("KİŞİSEL")).isEqualTo("kisisel");
        assertThat(Text.fold("ISPARTA")).isEqualTo("isparta");
        assertThat(Text.fold(null)).isNull();
    }

    @Test
    void likeEscaping() {
        assertThat(Text.escapeLike("50%_off\\")).isEqualTo("50" + "\\" + "%" + "\\" + "_off" + "\\" + "\\");
    }
}
