package com.teamwork.backend.notification.webpush;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.List;

import org.apache.hc.client5.http.DnsResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;

class WebPushPolicyTests {

	private final DnsResolver dns = mock(DnsResolver.class);

	private final WebPushEndpointPolicy policy = new WebPushEndpointPolicy(
			WebPushEndpointPolicy.allowedHosts("FCM.googleapis.com, *.notify.windows.com"), this.dns);

	@Test
	void endpointComparisonCanonicalizesHostAndPortButRetainsRawPathAndQuery() {
		String supplied = "https://FCM.googleapis.com:443/Wp/%2Fid?z=%3f&a=AbC";
		var parsed = this.policy.parse(supplied);
		assertThat(parsed.uri().toString()).isEqualTo(supplied);
		assertThat(parsed.key()).isEqualTo("https://fcm.googleapis.com/Wp/%2Fid?z=%3f&a=AbC");
		assertThat(this.policy.parse("https://WNS1.Notify.Windows.com/id").hostname())
			.isEqualTo("wns1.notify.windows.com");
		verifyNoInteractions(this.dns);
	}

	@ParameterizedTest
	@ValueSource(strings = {
		"http://fcm.googleapis.com/id", "https://fcm.googleapis.com:8443/id",
		"https://fcm.googleapis.com:/id", "https://fcm.googleapis.com:0443/id",
		"https://user@fcm.googleapis.com/id", "https://fcm.googleapis.com/id#fragment",
		"https://fcm.googleapis.com.evil.test/id", "https://evilnotify.windows.com/id",
		"https://notify.windows.com/id", "https://127.0.0.1/id", "https://[::1]/id"
	})
	void rejectsEndpointsOutsideContractBeforeDns(String url) {
		assertThatThrownBy(() -> this.policy.parse(url)).isInstanceOf(IllegalArgumentException.class);
		verifyNoInteractions(this.dns);
	}

	@ParameterizedTest
	@ValueSource(strings = {
		"0.0.0.0", "10.0.0.5", "100.64.0.1", "127.0.0.1", "169.254.169.254", "172.16.0.1",
		"192.168.0.5", "192.0.2.5", "198.18.0.1", "224.0.0.1", "::1", "::ffff:127.0.0.1",
		"fd12::1", "fe80::1", "2001:db8::1", "2002:7f00:1::", "3fff::1"
	})
	void rejectsWholeResolutionWhenAnyAddressIsNonPublic(String address) throws Exception {
		String hostname = "fcm.googleapis.com";
		when(this.dns.resolve(hostname)).thenReturn(new InetAddress[] {
				InetAddress.getByName("8.8.8.8"), InetAddress.getByName(address)
		});
		assertThatThrownBy(() -> this.policy.resolve(hostname)).isInstanceOf(UnknownHostException.class);
	}

	@Test
	void permitsPublicIpv4AndIpv6ForAllowedHost() throws Exception {
		String hostname = "fcm.googleapis.com";
		InetAddress[] values = { InetAddress.getByName("8.8.8.8"), InetAddress.getByName("2001:4860:4860::8888") };
		when(this.dns.resolve(hostname)).thenReturn(values);
		assertThat(this.policy.resolve(hostname)).containsExactly(values);
		assertThat(this.policy.resolveCanonicalHostname(hostname)).isEqualTo(hostname);
	}

	@Test
	void enabledSettingsLoadVapidAndDefaults() {
		var settings = WebPushSettings.load(validSettings());
		assertThat(settings.publicKey()).isEqualTo(WebPushTestKeys.PUBLIC);
		assertThat(settings.timeout()).isEqualTo(Duration.ofSeconds(10));
		assertThat(settings.ttlSeconds()).isEqualTo(300);
		assertThat(settings.toString()).doesNotContain(WebPushTestKeys.PRIVATE, WebPushTestKeys.PUBLIC);
	}

	@ParameterizedTest
	@CsvSource({
		"enabled,no,WEB_PUSH_ENABLED", "vapid-public-key,invalid,WEB_PUSH_VAPID_PUBLIC_KEY",
		"vapid-private-key,invalid,WEB_PUSH_VAPID_PRIVATE_KEY", "vapid-subject,mailto:bad,WEB_PUSH_VAPID_SUBJECT",
				"vapid-subject,mailto:bad@,WEB_PUSH_VAPID_SUBJECT",
		"allowed-hosts,a.example.test//abc,WEB_PUSH_ALLOWED_HOSTS", "timeout,0s,WEB_PUSH_TIMEOUT",
		"timeout,sensitive-invalid,WEB_PUSH_TIMEOUT", "ttl-seconds,-1,WEB_PUSH_TTL_SECONDS"
	})
	void rejectsInvalidSettingsWithoutIncludingTheirValues(String property, String value, String name) {
		assertThatThrownBy(() -> WebPushSettings.load(validSettings().withProperty("app.web-push." + property, value)))
			.isInstanceOf(IllegalArgumentException.class).hasMessageContaining(name).hasMessageNotContaining(value);
	}

	@Test
	void rejectsMismatchedVapidKeys() {
		assertThatThrownBy(() -> WebPushSettings.load(validSettings()
			.withProperty("app.web-push.vapid-public-key", WebPushTestKeys.BROWSER_PUBLIC)))
			.isInstanceOf(IllegalArgumentException.class).hasMessageContaining("WEB_PUSH_VAPID_PRIVATE_KEY");
	}

	private static MockEnvironment validSettings() {
		return new MockEnvironment().withProperty("app.web-push.enabled", "true")
			.withProperty("app.web-push.vapid-public-key", WebPushTestKeys.PUBLIC)
			.withProperty("app.web-push.vapid-private-key", WebPushTestKeys.PRIVATE)
			.withProperty("app.web-push.vapid-subject", "mailto:push@example.test")
			.withProperty("app.web-push.allowed-hosts", "fcm.googleapis.com,*.notify.windows.com")
			.withProperty("app.web-push.timeout", "10s").withProperty("app.web-push.ttl-seconds", "300");
	}

}
