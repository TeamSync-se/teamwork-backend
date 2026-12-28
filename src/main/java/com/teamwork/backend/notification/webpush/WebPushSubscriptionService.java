package com.teamwork.backend.notification.webpush;

import java.math.BigInteger;
import java.net.UnknownHostException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.common.error.FieldErrorDetail;
import com.teamwork.backend.common.error.FieldValidationException;
import com.teamwork.backend.notification.webpush.dto.WebPushConfigResponse;
import com.teamwork.backend.notification.webpush.dto.WebPushSubscriptionRequest;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

@Service
class WebPushSubscriptionService {

	private static final BigInteger MAX_SAFE_MILLIS = BigInteger.valueOf(9_007_199_254_740_991L);

	private final WebPushSettings settings;

	private final WebPushEndpointPolicy endpoints;

	private final WebPushSubscriptionRepository repository;

	private final Clock clock;

	WebPushSubscriptionService(WebPushSettings settings, WebPushEndpointPolicy endpoints,
			WebPushSubscriptionRepository repository, Clock clock) {
		this.settings = settings;
		this.endpoints = endpoints;
		this.repository = repository;
		this.clock = clock;
	}

	WebPushConfigResponse config() {
		return new WebPushConfigResponse(this.settings.enabled(), this.settings.publicKey());
	}

	WebPushSubscriptionRepository.Registration register(long userId, WebPushSubscriptionRequest request) {
		if (!this.settings.enabled()) {
			throw new BusinessException(WebPushErrorCode.WEB_PUSH_DISABLED);
		}

		List<FieldErrorDetail> errors = new ArrayList<>();
		WebPushEndpointPolicy.Endpoint endpoint = validateEndpoint(request.endpoint(), errors);
		WebPushSubscriptionRequest.Keys keys = request.keys();
		validateKeys(keys, errors);
		Instant expiration = validateExpiration(request.expirationTime(), errors);
		if (!errors.isEmpty()) {
			throw new FieldValidationException(errors);
		}

		// Kiểm tra DNS chỉ sau khi các trường còn lại hợp lệ. HTTP client sẽ áp dụng lại cùng chính sách lúc kết nối.
		try {
			this.endpoints.resolve(endpoint.hostname());
		}
		catch (UnknownHostException ex) {
			throw new FieldValidationException(List.of(
					new FieldErrorDetail("endpoint", "Địa chỉ dịch vụ Push không hợp lệ hoặc không khả dụng")));
		}

		try {
			return this.repository.register(userId, endpoint, keys.p256dh(), keys.auth(), expiration)
				.orElseThrow(() -> new BusinessException(WebPushErrorCode.PUSH_SUBSCRIPTION_CONFLICT));
		}
		catch (DataAccessException ex) {
			// Thông báo từ CSDL có thể chứa endpoint hoặc khóa subscription.
			throw new IllegalStateException("Không thể ghi dữ liệu đăng ký Web Push");
		}
	}

	void remove(long userId, long id) {
		try {
			if (!this.repository.remove(userId, id)) {
				throw new BusinessException(CommonErrorCode.NOT_FOUND, "Không tìm thấy đăng ký Web Push");
			}
		}
		catch (DataAccessException ex) {
			throw new IllegalStateException("Không thể xóa dữ liệu đăng ký Web Push");
		}
	}

	private WebPushEndpointPolicy.Endpoint validateEndpoint(String value, List<FieldErrorDetail> errors) {
		try {
			return this.endpoints.parse(value);
		}
		catch (IllegalArgumentException ex) {
			errors.add(new FieldErrorDetail("endpoint", "Endpoint phải là HTTPS của dịch vụ Push được phép"));
			return null;
		}
	}

	private static void validateKeys(WebPushSubscriptionRequest.Keys keys, List<FieldErrorDetail> errors) {
		try {
			WebPushKeys.publicKey(keys == null ? null : keys.p256dh());
		}
		catch (IllegalArgumentException ex) {
			errors.add(new FieldErrorDetail("keys.p256dh", "Cần khóa công khai P-256 dạng base64url không padding"));
		}
		try {
			WebPushKeys.auth(keys == null ? null : keys.auth());
		}
		catch (IllegalArgumentException ex) {
			errors.add(new FieldErrorDetail("keys.auth", "Cần khóa xác thực 16 byte dạng base64url không padding"));
		}
	}

	private Instant validateExpiration(BigInteger value, List<FieldErrorDetail> errors) {
		if (value == null) {
			return null;
		}
		if (value.signum() >= 0 && value.compareTo(MAX_SAFE_MILLIS) <= 0) {
			Instant instant = Instant.ofEpochMilli(value.longValueExact());
			if (instant.isAfter(this.clock.instant())) {
				return instant;
			}
		}
		errors.add(new FieldErrorDetail("expirationTime", "Hạn dùng phải là milliseconds hợp lệ trong tương lai"));
		return null;
	}

}
