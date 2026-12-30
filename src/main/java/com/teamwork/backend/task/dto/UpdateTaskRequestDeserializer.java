package com.teamwork.backend.task.dto;

import java.time.LocalDate;

import com.teamwork.backend.common.json.StrictJsonDeserializers;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/**
 * Bộ đọc JSON cho {@link UpdateTaskRequest}, phân biệt rõ trường không được gửi lên với trường gửi tường minh
 * giá trị {@code null} (ví dụ {@code {"description": null}} xóa mô tả, còn thiếu {@code "description"} giữ nguyên).
 */
final class UpdateTaskRequestDeserializer extends ValueDeserializer<UpdateTaskRequest> {

	@Override
	public UpdateTaskRequest deserialize(JsonParser parser, DeserializationContext context) throws JacksonException {
		if (parser.currentToken() != JsonToken.START_OBJECT) {
			return context.reportInputMismatch(UpdateTaskRequest.class, "Dữ liệu cập nhật phải là đối tượng JSON");
		}

		boolean titleProvided = false;
		String title = null;
		boolean descriptionProvided = false;
		String description = null;
		boolean dueDateProvided = false;
		LocalDate dueDate = null;

		while (parser.nextToken() != JsonToken.END_OBJECT) {
			if (parser.currentToken() != JsonToken.PROPERTY_NAME) {
				return context.reportInputMismatch(UpdateTaskRequest.class, "Định dạng đối tượng JSON không hợp lệ");
			}
			String fieldName = parser.currentName();
			JsonToken valueToken = parser.nextToken();
			switch (fieldName) {
				case "title" -> {
					titleProvided = true;
					title = (valueToken == JsonToken.VALUE_NULL) ? null
							: StrictJsonDeserializers.readStrictString(parser, context);
				}
				case "description" -> {
					descriptionProvided = true;
					description = (valueToken == JsonToken.VALUE_NULL) ? null
							: StrictJsonDeserializers.readStrictString(parser, context);
				}
				case "dueDate" -> {
					dueDateProvided = true;
					dueDate = (valueToken == JsonToken.VALUE_NULL) ? null
							: StrictJsonDeserializers.readStrictLocalDate(parser, context);
				}
				default -> parser.skipChildren();
			}
		}
		return new UpdateTaskRequest(titleProvided, title, descriptionProvided, description, dueDateProvided, dueDate);
	}

}
