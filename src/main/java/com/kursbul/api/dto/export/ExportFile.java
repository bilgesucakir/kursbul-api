package com.kursbul.api.dto.export;

/** A finished download: the bytes, an ASCII-safe file name and the content type. */
public record ExportFile(byte[] bytes, String fileName, String contentType) {

    public static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    public static final String PDF = "application/pdf";
}
