package com.teamwork.backend.auth;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Optional;

import javax.crypto.Mac;
import javax.crypto.SecretKey;

import com.teamwork.backend.config.JwtProperties;
import com.teamwork.backend.user.User;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Service;

/**
 * Token trong liên kết đặt lại mật khẩu (#36): JWT chứa id người dùng, thời hạn và dấu vân tay của mã băm mật khẩu lúc
 * phát hành. Mật khẩu đổi thì mã băm đổi, nên token cũ tự mất hiệu lực mà không cần lưu gì trong CSDL.
 * <p>
 * Ký bằng khóa riêng ({@link JwtProperties#derivedKey}), nên không dùng thay token đăng nhập được và ngược lại. Bộ giải
 * mã được giữ trong lớp này, không khai báo thành bean, để không lẫn với {@link JwtDecoder} của token đăng nhập.
 */
@Service
public class PasswordResetTokenService {

	static final Duration TTL = Duration.ofMinutes(30);

	private static final String KEY_PURPOSE = "password-reset";

	private static final String FINGERPRINT_CLAIM = "pwf";

	private final SecretKey key;

	private final Clock clock;

	private final JwtEncoder encoder;

	private final JwtDecoder decoder;

	public PasswordResetTokenService(JwtProperties properties, Clock clock) {
		this.key = properties.derivedKey(KEY_PURPOSE);
		this.clock = clock;
		this.encoder = NimbusJwtEncoder.withSecretKey(this.key).algorithm(MacAlgorithm.HS256).build();
		NimbusJwtDecoder nimbusDecoder = NimbusJwtDecoder.withSecretKey(this.key)
			.macAlgorithm(MacAlgorithm.HS256)
			.build();
		JwtTimestampValidator expiry = new JwtTimestampValidator(Duration.ZERO);
		expiry.setAllowEmptyExpiryClaim(false);
		expiry.setClock(clock);
		nimbusDecoder.setJwtValidator(expiry);
		this.decoder = nimbusDecoder;
	}

	/** Token có hạn {@link #TTL} kể từ bây giờ. */
	public String issue(User user) {
		Instant issuedAt = this.clock.instant().truncatedTo(ChronoUnit.SECONDS);
		JwtClaimsSet claims = JwtClaimsSet.builder()
			.subject(user.getId().toString())
			.issuedAt(issuedAt)
			.expiresAt(issuedAt.plus(TTL))
			.claim(FINGERPRINT_CLAIM, fingerprint(user))
			.build();
		JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
		return this.encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
	}

	/**
	 * Kiểm tra chữ ký và thời hạn. Nơi gọi còn phải kiểm tra {@link #isUnused} với tài khoản đọc từ CSDL.
	 *
	 * @return rỗng khi thiếu token, sai chữ ký hoặc hết hạn
	 */
	public Optional<ResetToken> verify(String token) {
		if (token == null || token.isBlank()) {
			return Optional.empty();
		}
		try {
			Jwt jwt = this.decoder.decode(token);
			return Optional.of(new ResetToken(Long.valueOf(jwt.getSubject()), jwt.getClaimAsString(FINGERPRINT_CLAIM)));
		}
		catch (JwtException ex) {
			return Optional.empty();
		}
	}

	/** Mật khẩu của người dùng chưa đổi kể từ khi phát hành token. */
	public boolean isUnused(ResetToken token, User user) {
		return MessageDigest.isEqual(fingerprint(user).getBytes(StandardCharsets.US_ASCII),
				token.passwordFingerprint().getBytes(StandardCharsets.US_ASCII));
	}

	/** Dùng HMAC thay vì đưa mã băm vào token, vì ai có token cũng đọc được nội dung của nó. */
	private String fingerprint(User user) {
		try {
			Mac mac = Mac.getInstance(this.key.getAlgorithm());
			mac.init(this.key);
			byte[] digest = mac.doFinal(user.getPasswordHash().getBytes(StandardCharsets.UTF_8));
			return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("Không tạo được dấu vân tay mật khẩu", ex);
		}
	}

	/** Nội dung của một token đã qua bước kiểm tra chữ ký và thời hạn. */
	public record ResetToken(Long userId, String passwordFingerprint) {
	}

}
