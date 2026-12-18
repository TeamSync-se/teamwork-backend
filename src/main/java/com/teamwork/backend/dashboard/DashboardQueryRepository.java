package com.teamwork.backend.dashboard;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;

import com.teamwork.backend.meeting.MeetingStatus;
import com.teamwork.backend.task.TaskStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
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
	 * Đếm tổng số nhiệm vụ chưa hoàn thành được giao cho {@code userId} thuộc các nhóm mà người đó hiện còn là
	 * thành viên; lọc theo {@code groupId} nếu khác {@code null}.
	 */
	long countAssignedOpenTasks(Long userId, Long groupId) {
		return countOpenTasks(userId, groupId, null);
	}

	/**
	 * Lấy một trang nhiệm vụ chưa hoàn thành được giao cho {@code userId}, sắp xếp ổn định theo {@code dueDate}
	 * tăng dần rồi {@code id} tăng dần.
	 */
	List<AssignedTaskRow> findAssignedOpenTasksPage(Long userId, Long groupId, long offset, int limit) {
		return findOpenTasks(userId, groupId, null, offset, limit);
	}

	/**
	 * Đếm tổng số nhiệm vụ chưa hoàn thành được giao cho {@code userId} có hạn {@code dueDate <= dueSoonCutoff}
	 * (bao gồm cả nhiệm vụ đã quá hạn).
	 */
	long countUpcomingDeadlines(Long userId, Long groupId, LocalDate dueSoonCutoff) {
		return countOpenTasks(userId, groupId, dueSoonCutoff);
	}

	/**
	 * Lấy tối đa {@code limit} nhiệm vụ sắp đến hạn (hoặc đã quá hạn chưa xong) theo thứ tự {@code dueDate} tăng
	 * dần rồi {@code id} tăng dần.
	 */
	List<AssignedTaskRow> findTopUpcomingDeadlines(Long userId, Long groupId, LocalDate dueSoonCutoff, int limit) {
		return findOpenTasks(userId, groupId, dueSoonCutoff, 0L, limit);
	}

	/**
	 * Đếm tổng số cuộc họp đang bình chọn hoặc đã chốt nhưng chưa kết thúc ({@code endTime > now}) mà {@code userId}
	 * tạo hoặc được mời, thuộc các nhóm người đó hiện còn tham gia; lọc theo {@code groupId} nếu khác {@code null}.
	 */
	long countUpcomingMeetings(Long userId, Long groupId, Instant now) {
		StringBuilder jpql = new StringBuilder("""
				SELECT COUNT(m.id)
				FROM Meeting m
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

		TypedQuery<Long> query = this.entityManager.createQuery(jpql.toString(), Long.class)
			.setParameter("userId", userId)
			.setParameter("votingStatus", MeetingStatus.VOTING)
			.setParameter("confirmedStatus", MeetingStatus.CONFIRMED)
			.setParameter("now", now);
		if (groupId != null) {
			query.setParameter("groupId", groupId);
		}
		return query.getSingleResult();
	}

	/**
	 * Lấy tối đa {@code limit} ID cuộc họp sắp tới theo đúng thứ tự Nhóm 1 ở #31: thời điểm bắt đầu tăng dần
	 * ({@code confirmedStartTime} nếu đã chốt, khung giờ sớm nhất nếu đang {@code VOTING}), sau đó {@code createdAt}
	 * tăng dần, {@code id} tăng dần.
	 */
	List<Long> findTopUpcomingMeetingIds(Long userId, Long groupId, Instant now, int limit) {
		StringBuilder sql = new StringBuilder("""
				SELECT m.id
				FROM meetings m
				JOIN group_members gm ON gm.group_id = m.group_id AND gm.user_id = :userId
				LEFT JOIN meeting_time_slots cs ON cs.id = m.confirmed_slot_id
				WHERE (m.creator_id = :userId
					OR EXISTS (SELECT 1 FROM meeting_participants mp WHERE mp.meeting_id = m.id AND mp.user_id = :userId))
				  AND (m.status = 'VOTING'
					OR (m.status = 'CONFIRMED' AND cs.end_time > :now))
				""");
		if (groupId != null) {
			sql.append("  AND m.group_id = :groupId\n");
		}
		sql.append("""
				ORDER BY
					COALESCE(cs.start_time, (SELECT MIN(s.start_time) FROM meeting_time_slots s WHERE s.meeting_id = m.id)) ASC NULLS LAST,
					m.created_at ASC,
					m.id ASC
				LIMIT :limit
				""");

		Query query = this.entityManager.createNativeQuery(sql.toString())
			.setParameter("userId", userId)
			.setParameter("now", now)
			.setParameter("limit", limit);
		if (groupId != null) {
			query.setParameter("groupId", groupId);
		}

		List<?> rows = query.getResultList();
		List<Long> ids = new ArrayList<>(rows.size());
		for (Object row : rows) {
			ids.add(((Number) row).longValue());
		}
		return ids;
	}

	/**
	 * Nạp chi tiết hiển thị trên Dashboard cho danh sách {@code meetingIds}.
	 */
	List<UpcomingMeetingRow> findUpcomingMeetingRowsByIds(Collection<Long> meetingIds) {
		if (meetingIds == null || meetingIds.isEmpty()) {
			return List.of();
		}
		List<Tuple> tuples = this.entityManager.createQuery("""
				SELECT m.id AS id,
					m.groupId AS groupId,
					g.name AS groupName,
					m.title AS title,
					m.status AS status,
					cs.startTime AS confirmedStartTime,
					cs.endTime AS confirmedEndTime,
					m.externalLink AS externalLink
				FROM Meeting m
				JOIN WorkGroup g ON g.id = m.groupId
				LEFT JOIN MeetingTimeSlot cs ON cs.id = m.confirmedSlotId
				WHERE m.id IN :meetingIds
				""", Tuple.class)
			.setParameter("meetingIds", meetingIds)
			.getResultList();

		return tuples.stream()
			.map((tuple) -> new UpcomingMeetingRow(
					tuple.get("id", Long.class),
					tuple.get("groupId", Long.class),
					tuple.get("groupName", String.class),
					tuple.get("title", String.class),
					tuple.get("status", MeetingStatus.class),
					tuple.get("confirmedStartTime", Instant.class),
					tuple.get("confirmedEndTime", Instant.class),
					tuple.get("externalLink", String.class)))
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

	private long countOpenTasks(Long userId, Long groupId, LocalDate dueSoonCutoff) {
		StringBuilder jpql = new StringBuilder("""
				SELECT COUNT(t.id)
				FROM Task t
				JOIN GroupMember gm ON gm.group.id = t.groupId AND gm.user.id = :userId
				WHERE t.assigneeId = :userId
				  AND t.status <> :doneStatus
				""");
		appendTaskFilters(jpql, groupId, dueSoonCutoff);

		TypedQuery<Long> query = this.entityManager.createQuery(jpql.toString(), Long.class);
		bindTaskParameters(query, userId, groupId, dueSoonCutoff);
		return query.getSingleResult();
	}

	private List<AssignedTaskRow> findOpenTasks(Long userId, Long groupId, LocalDate dueSoonCutoff, long offset,
			int limit) {
		StringBuilder jpql = new StringBuilder("""
				SELECT t.id AS id,
					t.title AS title,
					t.groupId AS groupId,
					g.name AS groupName,
					t.status AS status,
					t.dueDate AS dueDate
				FROM Task t
				JOIN WorkGroup g ON g.id = t.groupId
				JOIN GroupMember gm ON gm.group.id = t.groupId AND gm.user.id = :userId
				WHERE t.assigneeId = :userId
				  AND t.status <> :doneStatus
				""");
		appendTaskFilters(jpql, groupId, dueSoonCutoff);
		jpql.append("ORDER BY t.dueDate ASC, t.id ASC");

		TypedQuery<Tuple> query = this.entityManager.createQuery(jpql.toString(), Tuple.class);
		bindTaskParameters(query, userId, groupId, dueSoonCutoff);
		query.setFirstResult(Math.toIntExact(offset)).setMaxResults(limit);

		return query.getResultList()
			.stream()
			.map((tuple) -> new AssignedTaskRow(
					tuple.get("id", Long.class),
					tuple.get("title", String.class),
					tuple.get("groupId", Long.class),
					tuple.get("groupName", String.class),
					tuple.get("status", TaskStatus.class),
					tuple.get("dueDate", LocalDate.class)))
			.toList();
	}

	private static void appendTaskFilters(StringBuilder jpql, Long groupId, LocalDate dueSoonCutoff) {
		if (groupId != null) {
			jpql.append("  AND t.groupId = :groupId\n");
		}
		if (dueSoonCutoff != null) {
			jpql.append("  AND t.dueDate <= :dueSoonCutoff\n");
		}
	}

	private static void bindTaskParameters(TypedQuery<?> query, Long userId, Long groupId, LocalDate dueSoonCutoff) {
		query.setParameter("userId", userId).setParameter("doneStatus", TaskStatus.DONE);
		if (groupId != null) {
			query.setParameter("groupId", groupId);
		}
		if (dueSoonCutoff != null) {
			query.setParameter("dueSoonCutoff", dueSoonCutoff);
		}
	}

	record AssignedTaskRow(
			Long id,
			String title,
			Long groupId,
			String groupName,
			TaskStatus status,
			LocalDate dueDate) {

	}

	record UpcomingMeetingRow(
			Long id,
			Long groupId,
			String groupName,
			String title,
			MeetingStatus status,
			Instant confirmedStartTime,
			Instant confirmedEndTime,
			String externalLink) {

	}

}
