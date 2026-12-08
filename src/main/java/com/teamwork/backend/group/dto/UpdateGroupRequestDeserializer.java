package com.teamwork.backend.group.dto;

import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/**
 * Bộ đọc JSON cho {@link UpdateGroupRequest}, phân biệt trường không được gửi với trường gửi giá trị {@code null}:
 * {@code {"description": null}} xóa mô tả, còn thiếu {@code "description"} thì giữ nguyên.
 * <p>
 * {@code name} và {@code description} phải là chuỗi hoặc {@code null}. Giá trị kiểu khác (số, boolean, mảng) làm
 * hỏng bước đọc JSON và trả {@code 400 BAD_REQUEST}, thay vì được tự đổi thành chuỗi rồi lưu, giống phân hệ nhiệm
 * vụ.
 */
final class UpdateGroupRequestDeserializer extends ValueDeserializer<UpdateGroupRequest> {

	@Override
	public UpdateGroupRequest deserialize(JsonParser parser, DeserializationContext context) throws JacksonException {
		if (parser.currentToken() != JsonToken.START_OBJECT) {
			return context.reportInputMismatch(UpdateGroupRequest.class, "Dữ liệu cập nhật phải là đối tượng JSON");
		}

		boolean nameProvided = false;
		String name = null;
		boolean descriptionProvided = false;
		String description = null;

		while (parser.nextToken() != JsonToken.END_OBJECT) {
			if (parser.currentToken() != JsonToken.PROPERTY_NAME) {
				return context.reportInputMismatch(UpdateGroupRequest.class, "Định dạng đối tượng JSON không hợp lệ");
			}
			String fieldName = parser.currentName();
			parser.nextToken();
			switch (fieldName) {
				case "name" -> {
					nameProvided = true;
					name = readNullableString(parser, context);
				}
				case "description" -> {
					descriptionProvided = true;
					description = readNullableString(parser, context);
				}
				default -> parser.skipChildren();
			}
		}
		return new UpdateGroupRequest(nameProvided, name, descriptionProvided, description);
	}

	private static String readNullableString(JsonParser parser, DeserializationContext context)
			throws JacksonException {
		return switch (parser.currentToken()) {
			case VALUE_NULL -> null;
			case VALUE_STRING -> parser.getString();
			default -> context.reportInputMismatch(String.class, "Giá trị phải là chuỗi");
		};
	}

}
