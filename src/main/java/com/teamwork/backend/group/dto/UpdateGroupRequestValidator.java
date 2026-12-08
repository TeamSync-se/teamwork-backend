package com.teamwork.backend.group.dto;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

/**
 * Kiểm tra {@link UpdateGroupRequest}: phải gửi ít nhất một trong hai trường {@code name}, {@code description}; nếu
 * gửi {@code name} thì không được trống. Độ dài tối đa do {@code @Size} trên từng trường kiểm tra.
 */
public class UpdateGroupRequestValidator implements ConstraintValidator<ValidUpdateGroupRequest, UpdateGroupRequest> {

	@Override
	public boolean isValid(UpdateGroupRequest request, ConstraintValidatorContext context) {
		if (request == null) {
			return true;
		}
		if (!request.hasAnyField()) {
			// Thông điệp mặc định của ràng buộc, không gắn với trường nào (errors[].field là null)
			return false;
		}
		if (request.nameProvided() && (request.name() == null || request.name().isBlank())) {
			context.disableDefaultConstraintViolation();
			context.buildConstraintViolationWithTemplate("Tên nhóm không được để trống")
				.addPropertyNode("name")
				.addConstraintViolation();
			return false;
		}
		return true;
	}

}
