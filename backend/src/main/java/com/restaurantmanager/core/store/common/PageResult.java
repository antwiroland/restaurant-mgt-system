package com.restaurantmanager.core.store.common;

import java.util.List;

/** A page of a list: {@code items} of {@code total}, page numbers from 0. */
public record PageResult<T>(List<T> items, int page, int size, long total) {
    public static final int DEFAULT_SIZE = 25;
    public static final int MAX_SIZE = 200;

    public static <T> PageResult<T> of(List<T> all, Integer page, Integer size) {
        int s = size == null ? DEFAULT_SIZE : Math.max(1, Math.min(size, MAX_SIZE));
        int p = page == null ? 0 : Math.max(0, page);
        int from = Math.min(p * s, all.size());
        int to = Math.min(from + s, all.size());
        return new PageResult<>(List.copyOf(all.subList(from, to)), p, s, all.size());
    }
}
