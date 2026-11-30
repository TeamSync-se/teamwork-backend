package com.teamwork.backend.task.dto;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

/**
 * Kiểm tra {@link UpdateTaskRequest}: bắt buộc có ít nhất một trường trong
 * {@code title}, {@code description}, {@code dueDate}; chỉ kiểm tra tính hợp lệ của những trường được gửi lên.
 */
public class UpdateTaskRequestValidator implements ConstraintValidator<ValidUpdateTaskRequest, UpdateTaskRequest> {

	@Override
	public boolean isValid(UpdateTaskRequest request, ConstraintValidatorContext context) {
		if (request == null) {
			return true;
		}
		if (!request.hasAnyField()) {
			context.disableDefaultConstraintViolation();
			context.buildConstraintViolationWithTemplate("Cần cung cấp ít nhất một trường để cập nhật")
				.addConstraintViolation();
			return false;
		}

		boolean valid = true;
		context.disableDefaultConstraintViolation();
		if (request.titleProvided()) {
			String title = request.title();
			if (title == null || title.isBlank()) {
				context.buildConstraintViolationWithTemplate("Tên nhiệm vụ không được để trống")
					.addPropertyNode("title")
					.addConstraintViolation();
				valid = false;
			}
			else if (title.codePointCount(0, title.length()) > 255) {
				context.buildConstraintViolationWithTemplate("Tên nhiệm vụ tối đa 255 ký tự")
					.addPropertyNode("title")
					.addConstraintViolation();
				valid = false;
			}
		}
		if (request.dueDateProvided() && request.dueDate() == null) {
			context.buildConstraintViolationWithTemplate("Hạn chót không được để trống")
				.addPropertyNode("dueDate")
				.addConstraintViolation();
			valid = false;
		}
		return valid;
	}

}
