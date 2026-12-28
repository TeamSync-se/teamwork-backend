package com.teamwork.backend.notification.webpush;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import org.apache.hc.client5.http.DnsResolver;

final class WebPushEndpointPolicy implements DnsResolver {

	static final String FCM_HOST = "fcm.googleapis.com";

	static final String WNS_SUFFIX = ".notify.windows.com";

	private static final Pattern HOSTNAME = Pattern.compile(
			"(?=.{1,253}$)(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z](?:[a-z0-9-]{0,61}[a-z0-9])?");

	private final List<String> allowedHosts;

	private final DnsResolver dns;

	WebPushEndpointPolicy(List<String> allowedHosts, DnsResolver dns) {
		this.allowedHosts = allowedHosts;
		this.dns = dns;
	}

	static List<String> allowedHosts(String value) {
		List<String> hosts = Arrays.stream(value.split(",", -1))
			.map(String::trim).map(host -> host.toLowerCase(Locale.ROOT)).distinct().toList();
		for (String entry : hosts) {
			String host = entry.startsWith("*.") ? entry.substring(2) : entry;
			if (!HOSTNAME.matcher(host).matches()) {
				throw new IllegalArgumentException("WEB_PUSH_ALLOWED_HOSTS phải chứa hostname hợp lệ");
			}
		}
		return hosts;
	}

	Endpoint parse(String value) {
		if (value == null || value.isEmpty() || value.length() > 2048
				|| !value.chars().allMatch(character -> character >= 0x21 && character <= 0x7e)) {
			throw invalidEndpoint();
		}
		URI uri;
		try {
			uri = URI.create(value);
		}
		catch (IllegalArgumentException ex) {
			throw invalidEndpoint();
		}
		String hostname = uri.getHost();
		if (!"https".equalsIgnoreCase(uri.getScheme()) || hostname == null || uri.getRawUserInfo() != null
				|| uri.getRawFragment() != null || (uri.getPort() != -1 && uri.getPort() != 443)) {
			throw invalidEndpoint();
		}
		if (!uri.getRawAuthority().equalsIgnoreCase(hostname)
				&& !uri.getRawAuthority().equalsIgnoreCase(hostname + ":443")) {
			throw invalidEndpoint();
		}
		String host = hostname.toLowerCase(Locale.ROOT);
		if (!isAllowedHost(host)) {
			throw invalidEndpoint();
		}
		String query = uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery();
		return new Endpoint(uri, host, "https://" + host + uri.getRawPath() + query);
	}

	@Override
	public InetAddress[] resolve(String host) throws UnknownHostException {
		resolveCanonicalHostname(host);
		InetAddress[] addresses = this.dns.resolve(host);
		if (addresses == null || addresses.length == 0 || !Arrays.stream(addresses)
				.allMatch(WebPushEndpointPolicy::isPublicAddress)) {
			throw new UnknownHostException("Địa chỉ dịch vụ Push không được phép");
		}
		return addresses;
	}

	@Override
	public String resolveCanonicalHostname(String host) throws UnknownHostException {
		if (!isAllowedHost(host.toLowerCase(Locale.ROOT))) {
			throw new UnknownHostException("Hostname dịch vụ Push không được phép");
		}
		// Giữ hostname đã kiểm tra để xác minh chứng chỉ TLS.
		return host;
	}

	private boolean isAllowedHost(String host) {
		return HOSTNAME.matcher(host).matches() && this.allowedHosts.stream().anyMatch(entry ->
				entry.startsWith("*.") ? host.endsWith(entry.substring(1)) : host.equals(entry));
	}

	private static boolean isPublicAddress(InetAddress address) {
		byte[] bytes = address.getAddress();
		int first = Byte.toUnsignedInt(bytes[0]);
		int second = Byte.toUnsignedInt(bytes[1]);
		int third = Byte.toUnsignedInt(bytes[2]);
		if (address instanceof Inet4Address) {
			// Loại các mạng IPv4 dành riêng, nội bộ, loopback, multicast và địa chỉ thử nghiệm.
			return !(first == 0 || first == 10 || first == 127 || first >= 224
					|| (first == 100 && second >= 64 && second <= 127)
					|| (first == 169 && second == 254)
					|| (first == 172 && second >= 16 && second <= 31)
					|| (first == 192 && ((second == 0 && (third == 0 || third == 2))
							|| (second == 88 && third == 99) || second == 168))
					|| (first == 198 && (second == 18 || second == 19 || (second == 51 && third == 100)))
					|| (first == 203 && second == 0 && third == 113));
		}
		// Chỉ kết nối IPv6 global unicast, loại các dải chuyên dụng có thể chứa địa chỉ không công khai.
		return address instanceof Inet6Address && (first & 0xe0) == 0x20
				&& !(first == 0x20 && (second == 2
						|| (second == 1 && (third < 2 || (third == 0x0d && bytes[3] == (byte) 0xb8)))))
				&& !(first == 0x3f && second == 0xff && (third & 0xf0) == 0);
	}

	private static IllegalArgumentException invalidEndpoint() {
		return new IllegalArgumentException("Endpoint Web Push không hợp lệ");
	}

	record Endpoint(URI uri, String hostname, String key) {

		boolean isExpired(int status) {
			return (FCM_HOST.equals(hostname) && (status == 404 || status == 410))
					|| (hostname.endsWith(WNS_SUFFIX) && status == 404);
		}

		String origin() {
			return "https://" + hostname;
		}

		@Override
		public String toString() {
			return "Endpoint[redacted]";
		}

	}

}
