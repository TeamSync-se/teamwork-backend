package com.teamwork.backend.notification.webpush;

import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.Security;
import java.util.Base64;

import nl.martijndwars.webpush.Utils;
import org.bouncycastle.jce.interfaces.ECPublicKey;
import org.bouncycastle.jce.provider.BouncyCastleProvider;

final class WebPushKeys {

	private WebPushKeys() {
	}

	static KeyPair vapid(String publicValue, String privateValue) {
		Security.addProvider(new BouncyCastleProvider());
		ECPublicKey publicKey;
		try {
			publicKey = publicKey(publicValue);
		}
		catch (IllegalArgumentException ex) {
			throw new IllegalArgumentException("WEB_PUSH_VAPID_PUBLIC_KEY phải là khóa công khai P-256 hợp lệ");
		}
		try {
			PrivateKey privateKey = Utils.loadPrivateKey(decode(privateValue, 32));
			if (!Utils.verifyKeyPair(privateKey, publicKey)) {
				throw new IllegalArgumentException("Khóa không thuộc cùng một cặp");
			}
			return new KeyPair(publicKey, privateKey);
		}
		catch (GeneralSecurityException | IllegalArgumentException ex) {
			throw new IllegalArgumentException("WEB_PUSH_VAPID_PRIVATE_KEY phải hợp lệ và khớp khóa công khai");
		}
	}

	static ECPublicKey publicKey(String value) {
		byte[] bytes = decode(value, 65);
		if (bytes[0] != 4) {
			throw new IllegalArgumentException("Cần khóa P-256 không nén");
		}
		try {
			return (ECPublicKey) Utils.loadPublicKey(bytes);
		}
		catch (GeneralSecurityException | IllegalArgumentException ex) {
			throw new IllegalArgumentException("Khóa công khai không hợp lệ");
		}
	}

	static byte[] auth(String value) {
		return decode(value, 16);
	}

	private static byte[] decode(String value, int bytes) {
		if (value == null || value.length() != (bytes * 8 + 5) / 6 || !value.matches("[A-Za-z0-9_-]+")) {
			throw new IllegalArgumentException("Giá trị base64url không hợp lệ");
		}
		byte[] decoded = Base64.getUrlDecoder().decode(value);
		if (decoded.length != bytes || !Base64.getUrlEncoder().withoutPadding().encodeToString(decoded).equals(value)) {
			throw new IllegalArgumentException("Giá trị base64url không hợp lệ");
		}
		return decoded;
	}

}
