package com.teamwork.backend.meeting.dto;

import java.net.URI;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

public class ExternalLinkValidator implements ConstraintValidator<ExternalLink, String> {

	private static final int MAX_LENGTH = 500;

	@Override
	public boolean isValid(String externalLink, ConstraintValidatorContext context) {
		String message = errorMessage(externalLink);
		if (message == null) {
			return true;
		}
		context.disableDefaultConstraintViolation();
		context.buildConstraintViolationWithTemplate(message).addConstraintViolation();
		return false;
	}

	private static String errorMessage(String externalLink) {
		if (externalLink == null || externalLink.isEmpty()) {
			return null;
		}
		if (externalLink.length() > MAX_LENGTH) {
			return "Liên kết họp trực tuyến tối đa " + MAX_LENGTH + " ký tự";
		}
		if (containsWhitespace(externalLink) || !isValidHttpUrl(externalLink)) {
			return "Liên kết họp trực tuyến phải là URL bắt đầu bằng http:// hoặc https://";
		}
		return null;
	}

	private static boolean containsWhitespace(String value) {
		for (int i = 0; i < value.length(); i++) {
			if (Character.isWhitespace(value.charAt(i))) {
				return true;
			}
		}
		return false;
	}

	private static boolean isValidHttpUrl(String value) {
		try {
			URI uri = URI.create(value);
			String scheme = uri.getScheme();
			if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
				return false;
			}
			if (uri.getRawUserInfo() != null) {
				return false;
			}
			String host = uri.getHost();
			return host != null && !host.isBlank();
		}
		catch (IllegalArgumentException ex) {
			return false;
		}
	}

}
