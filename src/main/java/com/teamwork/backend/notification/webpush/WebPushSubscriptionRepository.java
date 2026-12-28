package com.teamwork.backend.notification.webpush;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class WebPushSubscriptionRepository {

	private final JdbcTemplate jdbc;

	WebPushSubscriptionRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	Optional<Registration> register(long userId, WebPushEndpointPolicy.Endpoint endpoint,
			String p256dh, String auth, Instant expirationTime) {
		// Một câu lệnh phân biệt tạo/cập nhật và không bao giờ ghi đè chủ sở hữu khi có cạnh tranh.
		return this.jdbc.query("""
				WITH proposed AS (SELECT nextval(pg_get_serial_sequence('web_push_subscriptions', 'id')) AS id)
				INSERT INTO web_push_subscriptions AS existing
					(id, user_id, endpoint, endpoint_key, p256dh, auth, expiration_time)
				SELECT id, ?, ?, ?, ?, ?, ? FROM proposed
				ON CONFLICT (endpoint_key) DO UPDATE SET
					endpoint = EXCLUDED.endpoint,
					p256dh = EXCLUDED.p256dh,
					auth = EXCLUDED.auth,
					expiration_time = EXCLUDED.expiration_time,
					version = existing.version + CASE WHEN
						(existing.p256dh, existing.auth, existing.expiration_time)
						IS DISTINCT FROM (EXCLUDED.p256dh, EXCLUDED.auth, EXCLUDED.expiration_time)
						THEN 1 ELSE 0 END
				WHERE existing.user_id = EXCLUDED.user_id
				RETURNING existing.id, existing.id = (SELECT id FROM proposed) AS created
				""", (row, index) -> new Registration(row.getLong("id"), row.getBoolean("created")),
				userId, endpoint.uri().toString(), endpoint.key(), p256dh, auth, utc(expirationTime))
			.stream().findFirst();
	}

	boolean remove(long userId, long id) {
		return this.jdbc.update("DELETE FROM web_push_subscriptions WHERE id = ? AND user_id = ?", id, userId) > 0;
	}

	List<SubscriptionVersion> activeVersions(long userId, Instant now) {
		return this.jdbc.query("""
				SELECT id, version FROM web_push_subscriptions
				WHERE user_id = ? AND (expiration_time IS NULL OR expiration_time > ?)
				ORDER BY id
				""", (row, index) -> new SubscriptionVersion(row.getLong("id"), row.getLong("version")),
				userId, utc(now));
	}

	Optional<Delivery> findCurrent(long userId, SubscriptionVersion version, Instant now) {
		return this.jdbc.query("""
				SELECT endpoint, p256dh, auth FROM web_push_subscriptions
				WHERE id = ? AND user_id = ? AND version = ? AND (expiration_time IS NULL OR expiration_time > ?)
				""", (row, index) -> delivery(row), version.id(), userId, version.version(), utc(now))
			.stream().findFirst();
	}

	void removeIfCurrent(long userId, SubscriptionVersion version) {
		this.jdbc.update("DELETE FROM web_push_subscriptions WHERE id = ? AND user_id = ? AND version = ?",
				version.id(), userId, version.version());
	}

	private static Delivery delivery(ResultSet row) throws SQLException {
		return new Delivery(row.getString("endpoint"), row.getString("p256dh"), row.getString("auth"));
	}

	private static OffsetDateTime utc(Instant instant) {
		return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
	}

	record Registration(long id, boolean created) {
	}

	record SubscriptionVersion(long id, long version) {
	}

	record Delivery(String endpoint, String p256dh, String auth) {

		@Override
		public String toString() {
			return "Delivery[redacted]";
		}

	}

}
