package com.teamwork.backend.common.page;

import java.util.List;
import java.util.function.Function;

import org.springframework.data.domain.Page;

/**
 * Response của danh sách có phân trang, theo mục 7 của {@code docs/api/conventions.md}.
 *
 * @param items các phần tử của trang hiện tại
 * @param page số trang, đếm từ 0
 * @param size số phần tử tối đa mỗi trang mà frontend đã yêu cầu
 * @param totalItems tổng số phần tử của mọi trang
 * @param totalPages tổng số trang
 */
public record PageResponse<T>(List<T> items, int page, int size, long totalItems, int totalPages) {

	/** Đổi một trang của Spring Data thành response, chuyển từng entity sang DTO bằng {@code mapper}. */
	public static <E, T> PageResponse<T> of(Page<E> page, Function<? super E, ? extends T> mapper) {
		List<T> items = page.getContent().stream().<T>map(mapper).toList();
		return new PageResponse<>(items, page.getNumber(), page.getSize(), page.getTotalElements(),
				page.getTotalPages());
	}

}
