package com.teamwork.backend.task.dto;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

/** Ràng buộc dữ liệu cập nhật từng phần cho {@link UpdateTaskRequest}. */
@Documented
@Constraint(validatedBy = UpdateTaskRequestValidator.class)
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface ValidUpdateTaskRequest {

	String message() default "Cần cung cấp ít nhất một trường để cập nhật";

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};

}
