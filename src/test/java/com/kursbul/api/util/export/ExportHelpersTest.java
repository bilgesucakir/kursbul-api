package com.kursbul.api.util.export;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** The pure helpers: formula guard and file names. */
class ExportHelpersTest {

    @Test
    void textThatCouldBeAFormulaGetsAnApostrophe() {
        for (String s : new String[]{"=1+1", "+1+1", "-1", "@SUM(A1)", "\t=x", "\r=x", "\n=x"}) {
            assertThat(SafeText.text(s)).as(s).isEqualTo("'" + s);
        }
        assertThat(SafeText.text("Ayşe")).isEqualTo("Ayşe");
        assertThat(SafeText.text("a=b")).isEqualTo("a=b");
        assertThat(SafeText.text(null)).isNull();
        assertThat(SafeText.text("")).isEmpty();
        assertThat(SafeText.text("x".repeat(40_000))).hasSize(SafeText.MAX);
    }

    @Test
    void phoneNumbersKeepTheirPlusButNothingElseDoes() {
        assertThat(SafeText.phone("+905551112233")).isEqualTo("+905551112233");
        assertThat(SafeText.phone("05551112233")).isEqualTo("05551112233");
        assertThat(SafeText.phone("+1+1")).isEqualTo("'+1+1");
        assertThat(SafeText.phone("=cmd|' /C calc'!A0")).startsWith("'=");
    }

    @Test
    void fileNamesAreAsciiSafe() {
        assertThat(ExportNames.slug("Çocuk Yüzme Şampiyonları")).isEqualTo("cocuk-yuzme-sampiyonlari");
        assertThat(ExportNames.slug("../../etc/passwd\"; rm -rf")).isEqualTo("etc-passwd-rm-rf");
        assertThat(ExportNames.slug("İİİ ıı ĞĞ")).isEqualTo("iii-ii-gg");
        assertThat(ExportNames.slug("???")).isEqualTo("kurs");
        assertThat(ExportNames.slug(null)).isEqualTo("kurs");
        assertThat(ExportNames.slug("a".repeat(100))).hasSize(40);
        assertThat(ExportNames.applicants("Voleybol 8-12", LocalDate.of(2026, 12, 4))).isEqualTo("basvurular-voleybol-8-12-04-12-2026.xlsx");
        assertThat(ExportNames.attendance(null, LocalDate.of(2026, 12, 4))).isEqualTo("yoklama-04-12-2026.xlsx");
        assertThat(ExportNames.dues("Yüzme", LocalDate.of(2026, 12, 4))).isEqualTo("aidat-yuzme-04-12-2026.xlsx");
        assertThat(ExportNames.equipment(LocalDate.of(2026, 12, 4))).isEqualTo("malzeme-04-12-2026.xlsx");
        assertThat(ExportNames.stats(LocalDate.of(2026, 12, 4))).isEqualTo("istatistikler-04-12-2026.xlsx");
    }
}
