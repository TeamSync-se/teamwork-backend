package com.teamwork.backend.dashboard;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import com.teamwork.backend.group.GroupRole;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import jakarta.persistence.Tuple;
import jakarta.persistence.TypedQuery;
import org.springframework.stereotype.Repository;

/**
 * Truy vấn chỉ đọc phục vụ thống kê tiến độ nhiệm vụ theo thành viên trong nhóm (#41), tách riêng để giữ nguyên
 * mã nguồn Dashboard cá nhân (#32) và gom nhóm trực tiếp trong PostgreSQL để không phát sinh N+1 query.
 */
@Repository
class MemberTaskStatsQueryRepository {

	private final EntityManager entityManager;

	MemberTaskStatsQueryRepository(EntityManager entityManager) {
		this.entityManager = entityManager;
	}

	/**
	 * Danh sách thành viên hiện tại của nhóm {@code groupId}, sắp xếp đồng nhất với
	 * {@code GET /api/groups/{groupId}/members} (#14): {@code LEADER} đứng đầu, sau đó {@code joinedAt} tăng dần,
	 * rồi {@code id} dòng {@code group_members} tăng dần.
	 */
	List<GroupMemberRow> findOrderedMembers(Long groupId) {
		TypedQuery<Tuple> query = this.entityManager.createQuery("""
				SELECT u.id AS userId,
					u.fullName AS fullName,
					gm.role AS role
				FROM GroupMember gm
				JOIN gm.user u
				WHERE gm.group.id = :groupId
				ORDER BY CASE WHEN gm.role = com.teamwork.backend.group.GroupRole.LEADER THEN 0 ELSE 1 END ASC,
					gm.joinedAt ASC,
					gm.id ASC
				""", Tuple.class)
			.setParameter("groupId", groupId);

		return query.getResultList()
			.stream()
			.map((tuple) -> new GroupMemberRow(
					tuple.get("userId", Long.class),
					tuple.get("fullName", String.class),
					tuple.get("role", GroupRole.class)))
			.toList();
	}

	/**
	 * Gom nhóm toàn bộ nhiệm vụ của nhóm {@code groupId} theo {@code assignee_id} trong một lần quét bảng
	 * {@code tasks}, bao gồm cả nhiệm vụ lịch sử của thành viên đã rời hoặc bị loại khỏi nhóm (#14).
	 */
	List<AssigneeTaskCountsRow> aggregateTaskStatsByAssignee(Long groupId, LocalDate today) {
		String sql = """
				SELECT
					t.assignee_id,
					COUNT(*) FILTER (WHERE t.status = 'TODO') AS todo_count,
					COUNT(*) FILTER (WHERE t.status = 'IN_PROGRESS') AS in_progress_count,
					COUNT(*) FILTER (WHERE t.status = 'DONE') AS done_count,
					COUNT(*) FILTER (WHERE t.status IN ('TODO', 'IN_PROGRESS') AND t.due_date < :today) AS overdue_count
				FROM tasks t
				WHERE t.group_id = :groupId
				GROUP BY t.assignee_id
				""";

		Query query = this.entityManager.createNativeQuery(sql)
			.setParameter("groupId", groupId)
			.setParameter("today", today);

		List<?> rows = query.getResultList();
		List<AssigneeTaskCountsRow> result = new ArrayList<>(rows.size());
		for (Object rawRow : rows) {
			Object[] row = (Object[]) rawRow;
			result.add(new AssigneeTaskCountsRow(
					((Number) row[0]).longValue(),
					((Number) row[1]).longValue(),
					((Number) row[2]).longValue(),
					((Number) row[3]).longValue(),
					((Number) row[4]).longValue()));
		}
		return result;
	}

	record GroupMemberRow(Long userId, String fullName, GroupRole role) {

	}

	record AssigneeTaskCountsRow(
			Long assigneeId,
			long todoCount,
			long inProgressCount,
			long doneCount,
			long overdueCount) {

		long totalTasks() {
			return this.todoCount + this.inProgressCount + this.doneCount;
		}

	}

}
