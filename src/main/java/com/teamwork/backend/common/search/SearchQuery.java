package com.teamwork.backend.common.search;

import java.util.List;

import com.teamwork.backend.common.error.FieldErrorDetail;
import com.teamwork.backend.common.error.FieldValidationException;

/**
 * Chuẩn hóa từ khóa tìm kiếm truyền qua query {@code q}.
 */
public final class SearchQuery {

	private SearchQuery() {
	}

	/**
	 * Bỏ khoảng trắng hai đầu của {@code q}; trả về chuỗi rỗng nếu {@code q} là {@code null}, hoặc ném lỗi
	 * kiểm tra dữ liệu nếu chứa ký tự NUL ({@code '\0'}) mà PostgreSQL từ chối.
	 */
	public static String normalize(String q) {
		if (q == null) {
			return "";
		}
		if (q.indexOf('\0') >= 0) {
			throw new FieldValidationException(
					List.of(new FieldErrorDetail("q", "Từ khóa tìm kiếm chứa ký tự không hợp lệ")));
		}
		return q.strip();
	}

}
