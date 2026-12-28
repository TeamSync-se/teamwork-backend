package com.teamwork.backend.dashboard;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.teamwork.backend.common.access.GroupAccessService;
import com.teamwork.backend.dashboard.MemberTaskStatsQueryRepository.AssigneeTaskCountsRow;
import com.teamwork.backend.dashboard.MemberTaskStatsQueryRepository.GroupMemberRow;
import com.teamwork.backend.dashboard.dto.GroupMemberTaskStatsResponse;
import com.teamwork.backend.dashboard.dto.MemberTaskStatsResponse;
import com.teamwork.backend.dashboard.dto.TaskStatsSummaryResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Nghiệp vụ thống kê tiến độ nhiệm vụ theo từng thành viên trong một nhóm (FR-15, FR-23, #41).
 */
@Service
public class MemberTaskStatsService {

	static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

	private final GroupAccessService groupAccessService;

	private final MemberTaskStatsQueryRepository queryRepository;

	private final Clock clock;

	public MemberTaskStatsService(GroupAccessService groupAccessService,
			MemberTaskStatsQueryRepository queryRepository, Clock clock) {
		this.groupAccessService = groupAccessService;
		this.queryRepository = queryRepository;
		this.clock = clock;
	}

	/**
	 * Trả về số liệu tổng hợp của toàn nhóm (bao gồm nhiệm vụ lịch sử của người đã rời nhóm) và số liệu theo từng
	 * thành viên hiện tại của nhóm {@code groupId}. Ngày hiện tại để xác định trễ hạn luôn suy ra theo múi giờ
	 * {@code Asia/Ho_Chi_Minh} từ {@link Clock} dùng chung, kể cả khi {@link Clock} đặt zone khác (như UTC).
	 */
	@Transactional(readOnly = true)
	public GroupMemberTaskStatsResponse getMemberTaskStats(Long groupId, Long currentUserId) {
		this.groupAccessService.requireMember(groupId, currentUserId);

		LocalDate today = this.clock.instant().atZone(VIETNAM_ZONE).toLocalDate();

		List<GroupMemberRow> memberRows = this.queryRepository.findOrderedMembers(groupId);
		List<AssigneeTaskCountsRow> countRows = this.queryRepository.aggregateTaskStatsByAssignee(groupId, today);

		long summaryTodo = 0L;
		long summaryInProgress = 0L;
		long summaryDone = 0L;
		long summaryOverdue = 0L;
		Map<Long, AssigneeTaskCountsRow> countsByAssignee = HashMap.newHashMap(countRows.size());
		for (AssigneeTaskCountsRow row : countRows) {
			countsByAssignee.put(row.assigneeId(), row);
			summaryTodo += row.todoCount();
			summaryInProgress += row.inProgressCount();
			summaryDone += row.doneCount();
			summaryOverdue += row.overdueCount();
		}

		TaskStatsSummaryResponse summary = new TaskStatsSummaryResponse(
				summaryTodo + summaryInProgress + summaryDone,
				summaryTodo,
				summaryInProgress,
				summaryDone,
				summaryOverdue);

		List<MemberTaskStatsResponse> members = memberRows.stream()
			.map((member) -> toMemberResponse(member, countsByAssignee.get(member.userId())))
			.toList();

		return new GroupMemberTaskStatsResponse(groupId, summary, members);
	}

	private static MemberTaskStatsResponse toMemberResponse(GroupMemberRow member, AssigneeTaskCountsRow counts) {
		if (counts == null) {
			return new MemberTaskStatsResponse(member.userId(), member.fullName(), member.role(), 0L, 0L, 0L, 0L, 0L);
		}
		return new MemberTaskStatsResponse(
				member.userId(),
				member.fullName(),
				member.role(),
				counts.totalTasks(),
				counts.todoCount(),
				counts.inProgressCount(),
				counts.doneCount(),
				counts.overdueCount());
	}

}
