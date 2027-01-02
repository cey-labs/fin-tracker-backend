package com.ceylabs.fintrackerbackend.dto;

import java.util.List;

/** One page of a longer list. Pages are numbered from 0. */
public record PageResponse<T>(List<T> items, int page, int size, long totalItems, int totalPages) {
}
