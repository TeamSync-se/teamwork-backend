package com.teamwork.backend.notification.webpush;

import java.net.URI;
import java.security.KeyPair;
import java.time.Duration;
import java.util.List;

import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.core.env.Environment;

record WebPushSettings(boolean enabled, String publicKey, KeyPair vapid, String subject,
		List<String> allowedHosts, Duration timeout, int ttlSeconds) {

	static WebPushSettings load(Environment environment) {
		String enabled = environment.getRequiredProperty("app.web-push.enabled");
		if ("false".equalsIgnoreCase(enabled)) {
			return new WebPushSettings(false, null, null, null, List.of(), Duration.ZERO, 0);
		}
		if (!"true".equalsIgnoreCase(enabled)) {
			throw new IllegalArgumentException("WEB_PUSH_ENABLED phải là true hoặc false");
		}
		// Thư viện mã hóa chỉ in dữ liệu nhạy cảm nếu cờ chẩn đoán này được bật.
		if ("1".equals(System.getenv("ECE_KEYLOG"))) {
			throw new IllegalArgumentException("Phải tắt ECE_KEYLOG khi bật Web Push");
		}
		String publicKey = environment.getRequiredProperty("app.web-push.vapid-public-key");
		KeyPair vapid = WebPushKeys.vapid(publicKey, environment.getRequiredProperty("app.web-push.vapid-private-key"));
		String subject = contact(environment.getRequiredProperty("app.web-push.vapid-subject"));
		List<String> hosts = WebPushEndpointPolicy.allowedHosts(environment.getRequiredProperty("app.web-push.allowed-hosts"));
		Duration timeout = timeout(environment.getRequiredProperty("app.web-push.timeout"));
		int ttl = ttl(environment.getRequiredProperty("app.web-push.ttl-seconds"));
		return new WebPushSettings(true, publicKey, vapid, subject, hosts, timeout, ttl);
	}

	private static String contact(String value) {
		try {
			URI uri = URI.create(value);
			if (uri.getRawFragment() == null && uri.getRawUserInfo() == null) {
				if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null) {
					return value;
				}
				if ("mailto".equalsIgnoreCase(uri.getScheme()) && uri.isOpaque()) {
					String mailbox = uri.getSchemeSpecificPart().split("[?]", 2)[0];
					InternetAddress address = new InternetAddress(mailbox, true);
					address.validate();
					if (!address.isGroup() && address.getPersonal() == null) {
						return value;
					}
				}
			}
		}
		catch (IllegalArgumentException | AddressException ex) {
			// Không đính kèm giá trị cấu hình hoặc lỗi gốc trong log khởi động.
		}
		throw new IllegalArgumentException("WEB_PUSH_VAPID_SUBJECT phải là URI liên hệ mailto hoặc https hợp lệ");
	}

	private static Duration timeout(String value) {
		try {
			Duration parsed = DurationStyle.detectAndParse(value);
			if (parsed.toMillis() > 0) {
				return parsed;
			}
		}
		catch (IllegalArgumentException | ArithmeticException ex) {
			// Thông báo cấu hình bên dưới chỉ chứa tên biến.
		}
		throw new IllegalArgumentException("WEB_PUSH_TIMEOUT phải là thời gian dương, tối thiểu 1 ms");
	}

	private static int ttl(String value) {
		try {
			int parsed = Integer.parseInt(value);
			if (parsed > 0) {
				return parsed;
			}
		}
		catch (NumberFormatException ex) {
			// Thông báo cấu hình bên dưới chỉ chứa tên biến.
		}
		throw new IllegalArgumentException("WEB_PUSH_TTL_SECONDS phải là số nguyên dương");
	}

	@Override
	public String toString() {
		return "WebPushSettings[enabled=" + enabled + "]";
	}

}
