package com.teamwork.backend.ai.dto;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

/**
 * Ràng buộc giữa các trường của {@link AiSummaryRequest}: khi gửi cả {@code from} và {@code to} thì
 * {@code from <= to} (dùng {@link #message()}); nguồn {@code GROUP_CHAT} không nhận {@code targetType} và
 * {@code targetId}; nguồn {@code THREAD} bắt buộc hai trường này, với {@code targetId} lớn hơn 0.
 */
@Documented
@Constraint(validatedBy = AiSummaryRequestValidator.class)
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface ValidAiSummaryRequest {

	String message() default "Thời điểm kết thúc phải sau hoặc bằng thời điểm bắt đầu";

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};

}
