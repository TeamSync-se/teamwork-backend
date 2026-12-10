package com.teamwork.backend.meeting.dto;

import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/**
 * Chỉ chấp nhận chuỗi JSON cho các trường {@code String}, chặn Jackson tự ép số hoặc boolean
 * sang {@code String} để trả về {@code 400 BAD_REQUEST} theo {@code docs/api/meetings.md}.
 */
final class StrictStringDeserializer extends ValueDeserializer<String> {

	@Override
	public String deserialize(JsonParser parser, DeserializationContext context) throws JacksonException {
		if (parser.currentToken() != JsonToken.VALUE_STRING) {
			return context.reportInputMismatch(String.class, "Giá trị phải là chuỗi");
		}
		return parser.getString();
	}

}
