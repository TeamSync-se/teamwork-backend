package com.teamwork.backend.meeting.dto;

import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;

import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.exc.InvalidFormatException;

/**
 * Chỉ nhận chuỗi thời điểm chuẩn ISO 8601 có múi giờ hoặc offset (ví dụ {@code 2026-11-28T09:00:00+07:00} hoặc
 * {@code 2026-11-28T02:00:00Z}); từ chối số nguyên epoch, mảng hoặc chuỗi thiếu offset để trả {@code 400 BAD_REQUEST}
 * đúng mục 3 của {@code docs/api/meetings.md}.
 */
final class IsoOffsetDateTimeDeserializer extends ValueDeserializer<OffsetDateTime> {

	@Override
	public OffsetDateTime deserialize(JsonParser parser, DeserializationContext context) throws JacksonException {
		if (parser.currentToken() != JsonToken.VALUE_STRING) {
			return context.reportInputMismatch(OffsetDateTime.class,
					"Thời điểm phải là chuỗi ISO 8601 có múi giờ hoặc offset");
		}
		String raw = parser.getString();
		try {
			return OffsetDateTime.parse(raw);
		}
		catch (DateTimeParseException ex) {
			throw InvalidFormatException.from(parser,
					"Thời điểm không đúng chuẩn ISO 8601 có múi giờ hoặc offset", raw, OffsetDateTime.class);
		}
	}

}
