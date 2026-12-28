package com.teamwork.backend.notification.webpush;

import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Security;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;

import nl.martijndwars.webpush.Utils;
import org.bouncycastle.jce.interfaces.ECPrivateKey;
import org.bouncycastle.jce.interfaces.ECPublicKey;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.util.BigIntegers;

final class WebPushTestKeys {

	static final KeyPair VAPID = generate();

	static final KeyPair BROWSER = generate();

	static final String PUBLIC = publicValue(VAPID);

	static final String PRIVATE = encode(BigIntegers.asUnsignedByteArray(32,
			((ECPrivateKey) VAPID.getPrivate()).getD()));

	static final String BROWSER_PUBLIC = publicValue(BROWSER);

	static final String AUTH = encode(new byte[16]);

	static final String OTHER_AUTH = encode(new byte[] { 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0 });

	private WebPushTestKeys() {
	}

	static KeyPair generate() {
		try {
			Security.addProvider(new BouncyCastleProvider());
			KeyPairGenerator generator = KeyPairGenerator.getInstance("EC", "BC");
			generator.initialize(new ECGenParameterSpec("secp256r1"));
			return generator.generateKeyPair();
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("Không sinh được khóa Web Push thử nghiệm", ex);
		}
	}

	static String publicValue(KeyPair keys) {
		return encode(Utils.encode((ECPublicKey) keys.getPublic()));
	}

	private static String encode(byte[] bytes) {
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

}
