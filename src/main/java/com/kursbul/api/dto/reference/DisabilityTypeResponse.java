package com.kursbul.api.dto.reference;

/** A disability type with its labels, e.g. VISUAL / Görme / Visual. */
public record DisabilityTypeResponse(String type, String nameTr, String nameEn) {
}
