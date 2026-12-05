package com.kursbul.api.dto.reference;

/** A lesson format with its labels, e.g. ONE_TO_ONE / Birebir / One to one. */
public record LessonFormatResponse(String format, String nameTr, String nameEn) {
}
