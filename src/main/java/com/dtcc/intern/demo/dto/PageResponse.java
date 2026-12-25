package com.dtcc.intern.demo.dto;

import java.util.List;
import java.util.function.Function;

/** Generic page wrapper for the paginated read-only query endpoints. */
public record PageResponse<T>(List<T> items, int page, int size, long totalElements, int totalPages) {

    public <R> PageResponse<R> map(Function<? super T, ? extends R> mapper) {
        return new PageResponse<>(items.stream().<R>map(mapper).toList(), page, size, totalElements, totalPages);
    }

    public static <T> PageResponse<T> of(List<T> items, int page, int size, long total) {
        return new PageResponse<>(items, page, size, total, (int) ((total + size - 1) / size));
    }
}
