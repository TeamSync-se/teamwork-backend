package com.teamwork.backend.common.json;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.regex.Pattern;

import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.exc.InvalidFormatException;

/**
 * Các bộ đọc JSON chặt kiểu dùng chung cho mọi phân hệ, chặn Jackson tự ép kiểu ngầm (ví dụ số/boolean sang
 * {@code String}, chuỗi sang {@code Long} hoặc ngày sai định dạng {@code yyyy-MM-dd}) để chuyển thành lỗi
 * {@code 400 BAD_REQUEST}. Khi gắn bằng {@code @JsonDeserialize}, trường {@code null} vẫn đọc thành
 * {@code null} để {@code @Valid} kiểm tra.
 */
public final class StrictJsonDeserializers {

	private static final Pattern ISO_DATE_PATTERN = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");

	private static final DateTimeFormatter STRICT_ISO_DATE = DateTimeFormatter.ofPattern("uuuu-MM-dd")
		.withResolverStyle(ResolverStyle.STRICT);

	private StrictJsonDeserializers() {
	}

	public static String readStrictString(JsonParser parser, DeserializationContext context) throws JacksonException {
		if (parser.currentToken() != JsonToken.VALUE_STRING) {
			return context.reportInputMismatch(String.class, "Giá trị phải là chuỗi");
		}
		return parser.getString();
	}

	public static LocalDate readStrictLocalDate(JsonParser parser, DeserializationContext context) throws JacksonException {
		if (parser.currentToken() != JsonToken.VALUE_STRING) {
			return context.reportInputMismatch(LocalDate.class, "Ngày phải có định dạng yyyy-MM-dd");
		}
		String raw = parser.getString();
		if (!ISO_DATE_PATTERN.matcher(raw).matches()) {
			throw InvalidFormatException.from(parser, "Ngày phải có định dạng yyyy-MM-dd", raw, LocalDate.class);
		}
		try {
			return LocalDate.parse(raw, STRICT_ISO_DATE);
		}
		catch (DateTimeParseException ex) {
			throw InvalidFormatException.from(parser, "Ngày không hợp lệ theo lịch dương", raw, LocalDate.class);
		}
	}

	public static final class StrictStringDeserializer extends ValueDeserializer<String> {

		@Override
		public String deserialize(JsonParser parser, DeserializationContext context) throws JacksonException {
			return readStrictString(parser, context);
		}

	}

	public static final class StrictLongDeserializer extends ValueDeserializer<Long> {

		@Override
		public Long deserialize(JsonParser parser, DeserializationContext context) throws JacksonException {
			if (parser.currentToken() != JsonToken.VALUE_NUMBER_INT) {
				return context.reportInputMismatch(Long.class, "Giá trị phải là số nguyên");
			}
			return parser.getLongValue();
		}

	}

	public static final class IsoLocalDateDeserializer extends ValueDeserializer<LocalDate> {

		@Override
		public LocalDate deserialize(JsonParser parser, DeserializationContext context) throws JacksonException {
			return readStrictLocalDate(parser, context);
		}

	}

}
