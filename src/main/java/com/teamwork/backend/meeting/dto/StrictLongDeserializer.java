package com.teamwork.backend.meeting.dto;

import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/**
 * Chỉ chấp nhận số nguyên JSON cho các ID dạng {@code Long}, chặn Jackson tự ép chuỗi số hoặc số thực
 * sang {@code Long} để trả về {@code 400 BAD_REQUEST} theo {@code docs/api/meetings.md}.
 */
final class StrictLongDeserializer extends ValueDeserializer<Long> {

	@Override
	public Long deserialize(JsonParser parser, DeserializationContext context) throws JacksonException {
		if (parser.currentToken() != JsonToken.VALUE_NUMBER_INT) {
			return context.reportInputMismatch(Long.class, "ID phải là số nguyên");
		}
		return parser.getLongValue();
	}

}
