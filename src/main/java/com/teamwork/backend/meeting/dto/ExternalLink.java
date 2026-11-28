package com.teamwork.backend.meeting.dto;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

/**
 * Kiểm tra liên kết nền tảng họp trực tuyến theo {@code docs/api/meetings.md}: tối đa 500 ký tự và phải là
 * URL {@code http://} hoặc {@code https://} có host hợp lệ. {@code null} hoặc chuỗi rỗng được coi là hợp lệ.
 */
@Documented
@Constraint(validatedBy = ExternalLinkValidator.class)
@Target({ ElementType.FIELD, ElementType.METHOD, ElementType.PARAMETER, ElementType.ANNOTATION_TYPE,
		ElementType.RECORD_COMPONENT })
@Retention(RetentionPolicy.RUNTIME)
public @interface ExternalLink {

	String message() default "Liên kết họp trực tuyến không hợp lệ";

	Class<?>[] groups() default {};

	Class<? extends Payload>[] payload() default {};

}
