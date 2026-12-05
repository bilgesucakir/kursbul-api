package com.kursbul.api.dto.common;

import java.util.List;
import java.util.function.Function;
import org.springframework.data.domain.Page;

/** The one paging envelope of list endpoints: the items of the requested page plus the totals. */
public record PageResponse<T>(List<T> items, int page, int size, long totalElements, int totalPages) {

    public static <S, T> PageResponse<T> of(Page<S> page, Function<S, T> mapper) {
        return new PageResponse<>(page.getContent().stream().map(mapper).toList(), page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }
}
