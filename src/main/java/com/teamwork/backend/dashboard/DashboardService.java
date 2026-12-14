package com.teamwork.backend.dashboard;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

import com.teamwork.backend.common.access.GroupAccessService;
import com.teamwork.backend.dashboard.DashboardQueryRepository.UpcomingMeetingRow;
import com.teamwork.backend.dashboard.dto.DashboardGroupSummaryResponse;
import com.teamwork.backend.dashboard.dto.DashboardMeetingResponse;
import com.teamwork.backend.dashboard.dto.DashboardResponse;
import com.teamwork.backend.dashboard.dto.DashboardTaskResponse;
import com.teamwork.backend.group.GroupMemberRepository;
import com.teamwork.backend.meeting.MeetingStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Nghiệp vụ tổng hợp Dashboard cá nhân và lọc theo nhóm (UC16, FR-23, FR-24, #32).
 */
@Service
public class DashboardService {

	static final int DUE_SOON_DAYS = 3;

	private static final Comparator<UpcomingMeetingRow> CONFIRMED_ORDER = Comparator
		.comparing(UpcomingMeetingRow::confirmedStartTime, Comparator.nullsLast(Comparator.naturalOrder()))
		.thenComparing(UpcomingMeetingRow::id);

	private static final Comparator<UpcomingMeetingRow> VOTING_ORDER = Comparator
		.comparing(UpcomingMeetingRow::earliestSlotStartTime, Comparator.nullsLast(Comparator.naturalOrder()))
		.thenComparing(UpcomingMeetingRow::createdAt, Comparator.nullsLast(Comparator.naturalOrder()))
		.thenComparing(UpcomingMeetingRow::id);

	private static final Comparator<UpcomingMeetingRow> UPCOMING_MEETING_ORDER = (first, second) -> {
		boolean firstConfirmed = first.status() == MeetingStatus.CONFIRMED;
		boolean secondConfirmed = second.status() == MeetingStatus.CONFIRMED;
		if (firstConfirmed != secondConfirmed) {
			return firstConfirmed ? -1 : 1;
		}
		return firstConfirmed ? CONFIRMED_ORDER.compare(first, second) : VOTING_ORDER.compare(first, second);
	};

	private final GroupAccessService groupAccessService;

	private final GroupMemberRepository groupMemberRepository;

	private final DashboardQueryRepository dashboardQueryRepository;

	private final Clock clock;

	public DashboardService(GroupAccessService groupAccessService, GroupMemberRepository groupMemberRepository,
			DashboardQueryRepository dashboardQueryRepository, Clock clock) {
		this.groupAccessService = groupAccessService;
		this.groupMemberRepository = groupMemberRepository;
		this.dashboardQueryRepository = dashboardQueryRepository;
		this.clock = clock;
	}

	/**
	 * Tổng hợp nhiệm vụ được giao, hạn sắp đến và lịch họp sắp tới trong phạm vi các nhóm mà {@code currentUserId}
	 * đang tham gia; khi {@code groupId} khác {@code null} thì kiểm tra quyền thành viên trước khi lọc theo nhóm đó.
	 */
	@Transactional(readOnly = true)
	public DashboardResponse getDashboard(Long currentUserId, Long groupId) {
		if (groupId != null) {
			this.groupAccessService.requireMember(groupId, currentUserId);
		}

		List<DashboardGroupSummaryResponse> groups = this.groupMemberRepository.findGroupsOfUser(currentUserId)
			.stream()
			.map((group) -> new DashboardGroupSummaryResponse(group.id(), group.name(), group.myRole()))
			.toList();

		if (groupId == null && groups.isEmpty()) {
			return new DashboardResponse(null, List.of(), List.of(), List.of(), List.of());
		}

		LocalDate today = LocalDate.now(this.clock);
		LocalDate dueSoonCutoff = today.plusDays(DUE_SOON_DAYS);
		Instant now = Instant.now(this.clock).truncatedTo(ChronoUnit.MICROS);

		List<DashboardTaskResponse> assignedTasks = this.dashboardQueryRepository
			.findAssignedOpenTasks(currentUserId, groupId)
			.stream()
			.map((row) -> new DashboardTaskResponse(
					row.id(),
					row.groupId(),
					row.groupName(),
					row.title(),
					row.description(),
					row.dueDate(),
					row.status(),
					row.dueDate().isBefore(today)))
			.toList();

		List<DashboardTaskResponse> upcomingDeadlines = assignedTasks.stream()
			.filter((task) -> !task.dueDate().isAfter(dueSoonCutoff))
			.toList();

		List<UpcomingMeetingRow> meetingRows = this.dashboardQueryRepository
			.findUpcomingMeetings(currentUserId, groupId, now)
			.stream()
			.sorted(UPCOMING_MEETING_ORDER)
			.toList();

		Set<Long> votedMeetingIds = meetingRows.isEmpty()
				? Set.of()
				: this.dashboardQueryRepository.findVotedMeetingIds(
						currentUserId,
						meetingRows.stream().map(UpcomingMeetingRow::id).toList());

		List<DashboardMeetingResponse> upcomingMeetings = meetingRows.stream()
			.map((row) -> new DashboardMeetingResponse(
					row.id(),
					row.groupId(),
					row.groupName(),
					row.title(),
					row.status(),
					row.confirmedStartTime(),
					row.confirmedEndTime(),
					row.externalLink(),
					votedMeetingIds.contains(row.id()),
					row.createdAt()))
			.toList();

		return new DashboardResponse(groupId, groups, assignedTasks, upcomingDeadlines, upcomingMeetings);
	}

}
