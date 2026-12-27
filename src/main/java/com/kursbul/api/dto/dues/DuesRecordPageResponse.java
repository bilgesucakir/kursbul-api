package com.kursbul.api.dto.dues;

import java.math.BigDecimal;
import java.util.List;

/** A page of recorded payments; {@code totalAmount} is the sum over every match (not only the page), in {@code currency} (TRY). */
public record DuesRecordPageResponse(List<DuesRecordResponse> items, int page, int size, long totalElements, int totalPages, BigDecimal totalAmount,
                                     String currency) {
}
