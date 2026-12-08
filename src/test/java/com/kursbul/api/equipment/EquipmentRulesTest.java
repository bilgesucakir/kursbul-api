package com.kursbul.api.equipment;

import static org.assertj.core.api.Assertions.assertThat;

import com.kursbul.api.util.equipment.EquipmentRules;
import org.junit.jupiter.api.Test;

/** The pure rules of equipment (doc 34): the match key (Turkish lower-casing, trimming, nothing else) and the quantity cell. No Spring context. */
class EquipmentRulesTest {

    @Test
    void sameNameInOtherCaseOrWithSpacesAtTheEndsIsTheSameType() {
        String forma = EquipmentRules.nameKey("Forma");
        assertThat(EquipmentRules.nameKey("forma")).isEqualTo(forma);
        assertThat(EquipmentRules.nameKey(" FORMA ")).isEqualTo(forma);
        assertThat(EquipmentRules.nameKey(" forma\t")).isEqualTo(forma); // no-break space and tab at the ends
        assertThat(EquipmentRules.nameKey("Çanta")).isEqualTo(EquipmentRules.nameKey("çanta"));
    }

    @Test
    void otherSpellingsAreOtherTypes() {
        assertThat(EquipmentRules.nameKey("Antrenman çantası")).isNotEqualTo(EquipmentRules.nameKey("Antrenman çantaları"));
        // inner spaces are kept: no collapsing
        assertThat(EquipmentRules.nameKey("Krampon 38")).isNotEqualTo(EquipmentRules.nameKey("Krampon  38"));
        // accents are kept: no stripping
        assertThat(EquipmentRules.nameKey("Canta")).isNotEqualTo(EquipmentRules.nameKey("Çanta"));
        assertThat(EquipmentRules.nameKey("Kaval çorap")).isNotEqualTo(EquipmentRules.nameKey("Kaval corap"));
    }

    @Test
    void turkishDottedAndDotlessIAreHandledWithTheTurkishRules() {
        // Capital dotted I becomes i, capital I becomes dotless i.
        assertThat(EquipmentRules.nameKey("İp")).isEqualTo("ip");
        assertThat(EquipmentRules.nameKey("İp")).isEqualTo(EquipmentRules.nameKey("ip"));
        assertThat(EquipmentRules.nameKey("ISI")).isEqualTo("ısı");
        assertThat(EquipmentRules.nameKey("ISI")).isEqualTo(EquipmentRules.nameKey("ısı"));
        // I and i are different letters in Turkish: "ISI" is not "isi", and "Isı" is not "İsi".
        assertThat(EquipmentRules.nameKey("ISI")).isNotEqualTo(EquipmentRules.nameKey("isi"));
        assertThat(EquipmentRules.nameKey("İSİ")).isEqualTo(EquipmentRules.nameKey("isi"));
        assertThat(EquipmentRules.nameKey("KIRMIZI FORMA")).isEqualTo("kırmızı forma");
        // A dotted capital I written as I + combining dot above is the same as the one letter.
        assertThat(EquipmentRules.nameKey("İp")).isEqualTo(EquipmentRules.nameKey("İp"));
    }

    @Test
    void quantityCellsReadWholeNumbersOnly() {
        assertThat(EquipmentRules.parseQuantity("50").value()).isEqualTo(50);
        assertThat(EquipmentRules.parseQuantity(" 50 ").value()).isEqualTo(50);
        assertThat(EquipmentRules.parseQuantity("0").value()).isEqualTo(0);
        assertThat(EquipmentRules.parseQuantity("50.0").value()).isEqualTo(50);
        assertThat(EquipmentRules.parseQuantity("50,00").value()).isEqualTo(50);
        assertThat(EquipmentRules.parseQuantity("1000000").value()).isEqualTo(1_000_000);

        assertThat(EquipmentRules.parseQuantity("").errorCode()).isEqualTo("QUANTITY_REQUIRED");
        assertThat(EquipmentRules.parseQuantity(null).errorCode()).isEqualTo("QUANTITY_REQUIRED");
        assertThat(EquipmentRules.parseQuantity("on").errorCode()).isEqualTo("QUANTITY_NOT_A_NUMBER");
        assertThat(EquipmentRules.parseQuantity("5 adet").errorCode()).isEqualTo("QUANTITY_NOT_A_NUMBER");
        assertThat(EquipmentRules.parseQuantity("=1+1").errorCode()).isEqualTo("QUANTITY_NOT_A_NUMBER");
        assertThat(EquipmentRules.parseQuantity("2.5").errorCode()).isEqualTo("QUANTITY_NOT_INTEGER");
        assertThat(EquipmentRules.parseQuantity("2,5").errorCode()).isEqualTo("QUANTITY_NOT_INTEGER");
        assertThat(EquipmentRules.parseQuantity("1.000").errorCode()).isEqualTo("QUANTITY_NOT_INTEGER"); // a thousands separator is not guessed
        assertThat(EquipmentRules.parseQuantity("-3").errorCode()).isEqualTo("QUANTITY_NEGATIVE");
        assertThat(EquipmentRules.parseQuantity("1000001").errorCode()).isEqualTo("QUANTITY_TOO_LARGE");
        assertThat(EquipmentRules.parseQuantity("99999999999999999999").errorCode()).isEqualTo("QUANTITY_TOO_LARGE");
    }

    @Test
    void namesAndNotesAreChecked() {
        assertThat(EquipmentRules.nameProblem(EquipmentRules.cleanName("  "))).isEqualTo(EquipmentRules.Problem.NAME_REQUIRED);
        assertThat(EquipmentRules.nameProblem(EquipmentRules.cleanName("a".repeat(100)))).isNull();
        assertThat(EquipmentRules.nameProblem(EquipmentRules.cleanName("a".repeat(101)))).isEqualTo(EquipmentRules.Problem.NAME_TOO_LONG);
        assertThat(EquipmentRules.nameProblem(EquipmentRules.cleanName("a\nb"))).isEqualTo(EquipmentRules.Problem.NAME_INVALID);
        assertThat(EquipmentRules.noteProblem("x".repeat(501))).isEqualTo(EquipmentRules.Problem.NOTE_TOO_LONG);
        assertThat(EquipmentRules.noteProblem("two\nlines")).isNull();
    }
}
