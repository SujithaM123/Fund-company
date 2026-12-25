package com.dtcc.intern.demo.repository;

import com.dtcc.intern.demo.dto.PageResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;

/** Small helpers shared by the repository interfaces' default methods. */
final class Paging {

    private Paging() {
    }

    /** The query endpoints treat a blank filter as "not supplied". */
    static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    static Pageable of(int page, int size) {
        return PageRequest.of(page, size);
    }

    static <T> PageResponse<T> toResponse(Page<T> result, int page, int size) {
        return PageResponse.of(result.getContent(), page, size, result.getTotalElements());
    }

    static BigDecimal orZero(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }
}
