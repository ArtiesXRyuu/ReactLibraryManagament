package com.example.LibraryEnd.responsemodels;

import java.util.List;
import java.util.Map;

import org.springframework.data.domain.Page;

public record EmbeddedPage<T>(Map<String, List<T>> _embedded, Metadata page) {

    public static <T> EmbeddedPage<T> of(String collection, Page<T> result) {
        return new EmbeddedPage<>(Map.of(collection, result.getContent()),
                new Metadata(result.getSize(), result.getTotalElements(), result.getTotalPages(), result.getNumber()));
    }

    public record Metadata(int size, long totalElements, int totalPages, int number) {
    }
}
