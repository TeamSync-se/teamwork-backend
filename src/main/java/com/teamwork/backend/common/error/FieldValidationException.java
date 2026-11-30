package com.teamwork.backend.common.error;

import java.util.List;
import java.util.Objects;

/**
 * Lỗi kiểm tra dữ liệu ở tầng service cần trả về HTTP 400 với mã {@code VALIDATION_ERROR} và danh sách
 * {@code errors} theo từng trường, dùng chung cho các quy tắc nghiệp vụ phụ thuộc trạng thái hệ thống (như kiểm tra
 * hạn theo đồng hồ hoặc thành viên thuộc nhóm).
 */
public class FieldValidationException extends RuntimeException {

	private final List<FieldErrorDetail> errors;

	public FieldValidationException(List<FieldErrorDetail> errors) {
		super(CommonErrorCode.VALIDATION_ERROR.defaultMessage());
		Objects.requireNonNull(errors, "Danh sách lỗi trường không được null");
		if (errors.isEmpty()) {
			throw new IllegalArgumentException("Danh sách lỗi trường không được rỗng");
		}
		this.errors = List.copyOf(errors);
	}

	public List<FieldErrorDetail> getErrors() {
		return this.errors;
	}

}
