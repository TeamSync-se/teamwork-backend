package com.teamwork.backend.group.dto;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

/** Ràng buộc phụ thuộc vào việc trường nào được gửi lên, cho {@link UpdateGroupRequest}. */
@Documented
@Constraint(validatedBy = UpdateGroupRequestValidator.class)
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface ValidUpdateGroupRequest {

	String message() default "Cần cung cấp ít nhất một trường để cập nhật";

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};

}
