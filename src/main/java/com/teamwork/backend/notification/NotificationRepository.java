package com.teamwork.backend.notification;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

/**
 * SQL có điều kiện để quyền truy cập, đánh dấu đọc và chống trùng được kiểm tra ngay tại CSDL.
 * Các truy vấn đếm và danh sách dùng chung điều kiện người nhận/thành viên.
 */
@Repository
public class NotificationRepository {

	private static final String VISIBLE = """
			n.recipient_id = ? AND EXISTS (
				SELECT 1 FROM group_members gm WHERE gm.group_id = n.group_id AND gm.user_id = n.recipient_id)
			""";

	private static final RowMapper<Notification> MAPPER = (row, index) -> new Notification(
			row.getLong("id"), row.getLong("recipient_id"), row.getLong("group_id"),
			NotificationType.valueOf(row.getString("type")),
			NotificationTargetType.valueOf(row.getString("target_type")),
			row.getLong("target_id"), row.getString("content"), row.getBoolean("is_read"),
			nullableInstant(row, "read_at"), row.getTimestamp("created_at").toInstant());

	private final JdbcTemplate jdbc;

	public NotificationRepository(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	public long countVisible(Long userId, Boolean isRead) {
		String sql = "SELECT COUNT(*) FROM notifications n WHERE " + VISIBLE;
		if (isRead != null) {
			return this.jdbc.queryForObject(sql + " AND n.is_read = ?", Long.class, userId, isRead);
		}
		return this.jdbc.queryForObject(sql, Long.class, userId);
	}

	public List<Notification> findVisible(Long userId, Boolean isRead, int limit, long offset) {
		String sql = "SELECT n.* FROM notifications n WHERE " + VISIBLE;
		String order = " ORDER BY n.created_at DESC, n.id DESC LIMIT ? OFFSET ?";
		if (isRead != null) {
			return this.jdbc.query(sql + " AND n.is_read = ?" + order, MAPPER, userId, isRead, limit, offset);
		}
		return this.jdbc.query(sql + order, MAPPER, userId, limit, offset);
	}

	public Optional<Notification> markRead(Long userId, Long notificationId, Instant now) {
		List<Notification> changed = this.jdbc.query("""
				UPDATE notifications n SET is_read = TRUE, read_at = ?
				WHERE n.id = ? AND n.is_read = FALSE AND
				""" + VISIBLE + " RETURNING n.*", MAPPER, Timestamp.from(now), notificationId, userId);
		if (!changed.isEmpty()) {
			return Optional.of(changed.getFirst());
		}
		return this.jdbc.query("SELECT n.* FROM notifications n WHERE n.id = ? AND " + VISIBLE,
				MAPPER, notificationId, userId).stream().findFirst();
	}

	public int markAllRead(Long userId, Instant now) {
		return this.jdbc.update("""
				UPDATE notifications n SET is_read = TRUE, read_at = ?
				WHERE n.is_read = FALSE AND
				""" + VISIBLE, Timestamp.from(now), userId);
	}

	public Optional<Notification> insert(Long recipientId, Long groupId, NotificationType type,
			NotificationTargetType targetType, Long targetId, String content, Instant now) {
		// ON CONFLICT chỉ bỏ qua thông báo nhắc hạn trùng theo partial unique index.
		return this.jdbc.query("""
				INSERT INTO notifications
					(recipient_id, group_id, type, target_type, target_id, content, created_at)
				SELECT ?, ?, ?, ?, ?, ?, ?
				WHERE EXISTS (SELECT 1 FROM group_members WHERE group_id = ? AND user_id = ?)
				ON CONFLICT (recipient_id, target_type, target_id, type)
					WHERE type = 'TASK_DEADLINE_SOON' DO NOTHING
				RETURNING *
				""", MAPPER, recipientId, groupId, type.name(), targetType.name(), targetId, content,
				Timestamp.from(now), groupId, recipientId).stream().findFirst();
	}

	public List<DeadlineTask> findDeadlineCandidates(LocalDate today) {
		return this.jdbc.query("""
				SELECT t.id, t.group_id FROM tasks t
				JOIN group_members gm ON gm.group_id = t.group_id AND gm.user_id = t.assignee_id
				WHERE t.status <> 'DONE' AND t.due_date BETWEEN ? AND ?
				  AND NOT EXISTS (
					SELECT 1 FROM notifications n WHERE n.recipient_id = t.assignee_id
					  AND n.target_type = 'TASK' AND n.target_id = t.id AND n.type = 'TASK_DEADLINE_SOON')
				ORDER BY t.id
				""", (row, index) -> new DeadlineTask(row.getLong("id"), row.getLong("group_id")),
				today, today.plusDays(1));
	}

	private static Instant nullableInstant(ResultSet row, String column) throws SQLException {
		Timestamp value = row.getTimestamp(column);
		return value == null ? null : value.toInstant();
	}

	public record DeadlineTask(Long id, Long groupId) {
	}
}
