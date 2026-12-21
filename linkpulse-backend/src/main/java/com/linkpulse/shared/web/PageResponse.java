package com.linkpulse.shared.web;

import org.springframework.data.domain.Page;

import java.util.List;

/**
 * One page of a list endpoint. Returned instead of Spring's {@link Page}, whose
 * JSON structure is not guaranteed to stay the same between versions.
 *
 * @param page zero-based page number
 * @param size page size actually used, after the server's limit
 */
public record PageResponse<T>(List<T> items, int page, int size, long totalItems) {

    public static <T> PageResponse<T> from(Page<T> page) {
        return new PageResponse<>(page.getContent(), page.getNumber(), page.getSize(), page.getTotalElements());
    }
}
