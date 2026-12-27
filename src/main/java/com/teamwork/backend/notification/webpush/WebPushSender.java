package com.teamwork.backend.notification.webpush;

import java.security.GeneralSecurityException;
import java.security.interfaces.ECPrivateKey;
import java.time.Clock;
import java.time.Duration;
import java.util.Date;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import nl.martijndwars.webpush.AbstractPushService;
import nl.martijndwars.webpush.Encoding;
import tools.jackson.databind.json.JsonMapper;

class WebPushSender {

	private final WebPushSettings settings;

	private final WebPushTransport transport;

	private final JsonMapper json;

	private final Clock clock;

	WebPushSender(WebPushSettings settings, WebPushTransport transport, JsonMapper json, Clock clock) {
		this.settings = settings;
		this.transport = transport;
		this.json = json;
		this.clock = clock;
	}

	int send(WebPushEndpointPolicy.Endpoint endpoint, WebPushSubscriptionRepository.Delivery subscription,
			WebPushMessage message)
			throws GeneralSecurityException, JOSEException, InterruptedException, ExecutionException, TimeoutException {
		byte[] payload = this.json.writeValueAsBytes(message);
		byte[] ciphertext = AbstractPushService.encrypt(payload, WebPushKeys.publicKey(subscription.p256dh()),
				WebPushKeys.auth(subscription.auth()), Encoding.AES128GCM).getCiphertext();
		return this.transport.post(endpoint.uri(), ciphertext, authorization(endpoint), this.settings.ttlSeconds());
	}

	private String authorization(WebPushEndpointPolicy.Endpoint endpoint) throws JOSEException {
		var claims = new JWTClaimsSet.Builder()
			.audience(endpoint.origin())
			.subject(this.settings.subject())
			.expirationTime(Date.from(this.clock.instant().plus(Duration.ofHours(12))))
			.build();
		SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).type(JOSEObjectType.JWT).build(), claims);
		jwt.sign(new ECDSASigner((ECPrivateKey) this.settings.vapid().getPrivate()));
		return "vapid t=" + jwt.serialize() + ", k=" + this.settings.publicKey();
	}

}
