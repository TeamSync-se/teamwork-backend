package com.teamwork.backend.notification.webpush.dto;

import java.math.BigInteger;

import io.swagger.v3.oas.annotations.media.Schema;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;

public record WebPushSubscriptionRequest(
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 2048, format = "uri")
		@JsonDeserialize(using = StringValue.class)
		String endpoint,

		@Schema(requiredMode = Schema.RequiredMode.REQUIRED)
		Keys keys,

		@Schema(types = { "integer", "null" }, format = "int64", maximum = "9007199254740991")
		@JsonDeserialize(using = IntegerValue.class)
		BigInteger expirationTime) {

	public record Keys(
			@Schema(requiredMode = Schema.RequiredMode.REQUIRED, minLength = 87, maxLength = 87)
			@JsonDeserialize(using = StringValue.class)
			String p256dh,

			@Schema(requiredMode = Schema.RequiredMode.REQUIRED, minLength = 22, maxLength = 22)
			@JsonDeserialize(using = StringValue.class)
			String auth) {

		@Override
		public String toString() {
			return "Keys[redacted]";
		}

	}

	@Override
	public String toString() {
		return "WebPushSubscriptionRequest[redacted]";
	}

	public static final class StringValue extends ValueDeserializer<String> {

		@Override
		public String deserialize(JsonParser parser, DeserializationContext context) {
			if (parser.currentToken() != JsonToken.VALUE_STRING) {
				return context.reportInputMismatch(String.class, "Giá trị phải là chuỗi JSON");
			}
			return parser.getString();
		}

	}

	public static final class IntegerValue extends ValueDeserializer<BigInteger> {

		@Override
		public BigInteger deserialize(JsonParser parser, DeserializationContext context) {
			if (parser.currentToken() != JsonToken.VALUE_NUMBER_INT) {
				return context.reportInputMismatch(BigInteger.class, "Giá trị phải là số nguyên JSON");
			}
			return parser.getBigIntegerValue();
		}

	}

}
