package com.kursbul.api.dto.dues;

import java.math.BigDecimal;
import java.util.List;

/**
 * A page of the paid-until view. {@code overdueStudentCount} (each student once) and {@code overdueAmount} (the sum of {@code amount}) are over every
 * match with {@code overdue == true}, not only the page.
 */
public record DuesStatusPageResponse(List<DuesStatusResponse> items, int page, int size, long totalElements, int totalPages, long overdueStudentCount,
                                     BigDecimal overdueAmount, String currency) {
}
