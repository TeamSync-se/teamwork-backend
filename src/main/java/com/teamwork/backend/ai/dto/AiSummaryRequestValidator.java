package com.teamwork.backend.ai.dto;

import com.teamwork.backend.ai.SummarySourceType;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

/**
 * Kiểm tra ràng buộc giữa các trường của {@link AiSummaryRequest}, mỗi lỗi gắn vào đúng trường của nó:
 * <ul>
 * <li>Nguồn {@code GROUP_CHAT} không nhận {@code targetType} và {@code targetId}: hai trường này chỉ dùng với
 * {@code THREAD}.</li>
 * <li>Nguồn {@code THREAD} bắt buộc {@code targetType} và {@code targetId}, với {@code targetId} lớn hơn 0. Câu báo
 * lỗi giống API thread ({@code docs/api/threads.md}).</li>
 * <li>Khi gửi cả {@code from} và {@code to} thì {@code from} không được sau {@code to}. So sánh theo thời điểm tuyệt
 * đối, nên hai giá trị khác offset vẫn so đúng. Lỗi gắn vào trường {@code to}.</li>
 * </ul>
 */
public class AiSummaryRequestValidator implements ConstraintValidator<ValidAiSummaryRequest, AiSummaryRequest> {

	static final String TARGET_TYPE_NOT_ALLOWED = "Tóm tắt kênh tin nhắn nhóm không nhận targetType";

	static final String TARGET_ID_NOT_ALLOWED = "Tóm tắt kênh tin nhắn nhóm không nhận targetId";

	static final String TARGET_TYPE_REQUIRED = "Loại đối tượng không được để trống";

	static final String TARGET_ID_REQUIRED = "Mã đối tượng không được để trống";

	static final String TARGET_ID_NOT_POSITIVE = "Mã đối tượng phải lớn hơn 0";

	@Override
	public boolean isValid(AiSummaryRequest request, ConstraintValidatorContext context) {
		if (request == null) {
			return true;
		}
		context.disableDefaultConstraintViolation();
		boolean valid = true;
		if (request.sourceType() == SummarySourceType.GROUP_CHAT) {
			if (request.targetType() != null) {
				valid = reject(context, "targetType", TARGET_TYPE_NOT_ALLOWED);
			}
			if (request.targetId() != null) {
				valid = reject(context, "targetId", TARGET_ID_NOT_ALLOWED);
			}
		}
		if (request.sourceType() == SummarySourceType.THREAD) {
			if (request.targetType() == null) {
				valid = reject(context, "targetType", TARGET_TYPE_REQUIRED);
			}
			if (request.targetId() == null) {
				valid = reject(context, "targetId", TARGET_ID_REQUIRED);
			}
			else if (request.targetId() <= 0) {
				valid = reject(context, "targetId", TARGET_ID_NOT_POSITIVE);
			}
		}
		if (request.from() != null && request.to() != null
				&& request.from().toInstant().isAfter(request.to().toInstant())) {
			valid = reject(context, "to", context.getDefaultConstraintMessageTemplate());
		}
		return valid;
	}

	private static boolean reject(ConstraintValidatorContext context, String field, String message) {
		context.buildConstraintViolationWithTemplate(message).addPropertyNode(field).addConstraintViolation();
		return false;
	}

}
