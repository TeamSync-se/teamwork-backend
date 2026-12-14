package com.teamwork.backend.dashboard;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Set;

import com.teamwork.backend.meeting.MeetingStatus;
import com.teamwork.backend.task.TaskStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Tuple;
import jakarta.persistence.TypedQuery;
import org.springframework.stereotype.Repository;

/**
 * Truy vấn chỉ đọc phục vụ Dashboard cá nhân (#32), tách riêng trong package {@code dashboard} để không chạm vào
 * repository của phân hệ khác và tránh phát sinh truy vấn N+1.
 */
@Repository
class DashboardQueryRepository {

	private final EntityManager entityManager;

	DashboardQueryRepository(EntityManager entityManager) {
		this.entityManager = entityManager;
	}

	/**
	 * Lấy các nhiệm vụ chưa hoàn thành được giao cho {@code userId} thuộc các nhóm mà người đó hiện còn là thành
	 * viên; lọc theo {@code groupId} nếu khác {@code null}.
	 */
	List<AssignedTaskRow> findAssignedOpenTasks(Long userId, Long groupId) {
		StringBuilder jpql = new StringBuilder("""
				SELECT t.id AS id,
					t.groupId AS groupId,
					g.name AS groupName,
					t.title AS title,
					t.description AS description,
					t.dueDate AS dueDate,
					t.status AS status
				FROM Task t
				JOIN WorkGroup g ON g.id = t.groupId
				JOIN GroupMember gm ON gm.group.id = t.groupId AND gm.user.id = :userId
				WHERE t.assigneeId = :userId
				  AND t.status <> :doneStatus
				""");
		if (groupId != null) {
			jpql.append("  AND t.groupId = :groupId\n");
		}
		jpql.append("ORDER BY t.dueDate ASC, t.id ASC");

		TypedQuery<Tuple> query = this.entityManager.createQuery(jpql.toString(), Tuple.class)
			.setParameter("userId", userId)
			.setParameter("doneStatus", TaskStatus.DONE);
		if (groupId != null) {
			query.setParameter("groupId", groupId);
		}

		return query.getResultList()
			.stream()
			.map((tuple) -> new AssignedTaskRow(
					tuple.get("id", Long.class),
					tuple.get("groupId", Long.class),
					tuple.get("groupName", String.class),
					tuple.get("title", String.class),
					tuple.get("description", String.class),
					tuple.get("dueDate", LocalDate.class),
					tuple.get("status", TaskStatus.class)))
			.toList();
	}

	/**
	 * Lấy các cuộc họp đang bình chọn hoặc đã chốt nhưng chưa kết thúc ({@code endTime > now}) mà {@code userId}
	 * tạo hoặc được mời, thuộc các nhóm người đó hiện còn tham gia; lọc theo {@code groupId} nếu khác {@code null}.
	 */
	List<UpcomingMeetingRow> findUpcomingMeetings(Long userId, Long groupId, Instant now) {
		StringBuilder jpql = new StringBuilder("""
				SELECT m.id AS id,
					m.groupId AS groupId,
					g.name AS groupName,
					m.title AS title,
					m.status AS status,
					cs.startTime AS confirmedStartTime,
					cs.endTime AS confirmedEndTime,
					m.externalLink AS externalLink,
					(SELECT MIN(s.startTime) FROM MeetingTimeSlot s WHERE s.meetingId = m.id) AS earliestSlotStartTime,
					m.createdAt AS createdAt
				FROM Meeting m
				JOIN WorkGroup g ON g.id = m.groupId
				JOIN GroupMember gm ON gm.group.id = m.groupId AND gm.user.id = :userId
				LEFT JOIN MeetingTimeSlot cs ON cs.id = m.confirmedSlotId
				WHERE (m.creatorId = :userId
					OR EXISTS (SELECT 1 FROM MeetingParticipant mp WHERE mp.meetingId = m.id AND mp.userId = :userId))
				  AND (m.status = :votingStatus
					OR (m.status = :confirmedStatus AND cs.endTime > :now))
				""");
		if (groupId != null) {
			jpql.append("  AND m.groupId = :groupId\n");
		}
		jpql.append("ORDER BY m.id ASC");

		TypedQuery<Tuple> query = this.entityManager.createQuery(jpql.toString(), Tuple.class)
			.setParameter("userId", userId)
			.setParameter("votingStatus", MeetingStatus.VOTING)
			.setParameter("confirmedStatus", MeetingStatus.CONFIRMED)
			.setParameter("now", now);
		if (groupId != null) {
			query.setParameter("groupId", groupId);
		}

		return query.getResultList()
			.stream()
			.map((tuple) -> new UpcomingMeetingRow(
					tuple.get("id", Long.class),
					tuple.get("groupId", Long.class),
					tuple.get("groupName", String.class),
					tuple.get("title", String.class),
					tuple.get("status", MeetingStatus.class),
					tuple.get("confirmedStartTime", Instant.class),
					tuple.get("confirmedEndTime", Instant.class),
					tuple.get("externalLink", String.class),
					tuple.get("earliestSlotStartTime", Instant.class),
					tuple.get("createdAt", Instant.class)))
			.toList();
	}

	/**
	 * Tập ID các cuộc họp trong {@code meetingIds} mà {@code userId} đã bình chọn ít nhất một khung giờ.
	 */
	Set<Long> findVotedMeetingIds(Long userId, Collection<Long> meetingIds) {
		if (meetingIds == null || meetingIds.isEmpty()) {
			return Set.of();
		}
		List<Long> votedIds = this.entityManager.createQuery("""
				SELECT DISTINCT s.meetingId
				FROM MeetingVote v
				JOIN MeetingTimeSlot s ON s.id = v.slotId
				WHERE v.userId = :userId
				  AND s.meetingId IN :meetingIds
				""", Long.class)
			.setParameter("userId", userId)
			.setParameter("meetingIds", meetingIds)
			.getResultList();
		return Set.copyOf(votedIds);
	}

	record AssignedTaskRow(
			Long id,
			Long groupId,
			String groupName,
			String title,
			String description,
			LocalDate dueDate,
			TaskStatus status) {

	}

	record UpcomingMeetingRow(
			Long id,
			Long groupId,
			String groupName,
			String title,
			MeetingStatus status,
			Instant confirmedStartTime,
			Instant confirmedEndTime,
			String externalLink,
			Instant earliestSlotStartTime,
			Instant createdAt) {

	}

}
