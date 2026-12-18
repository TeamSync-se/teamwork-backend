package com.teamwork.backend.dashboard;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.teamwork.backend.common.access.GroupAccessService;
import com.teamwork.backend.common.page.PageResponse;
import com.teamwork.backend.dashboard.DashboardQueryRepository.AssignedTaskRow;
import com.teamwork.backend.dashboard.DashboardQueryRepository.UpcomingMeetingRow;
import com.teamwork.backend.dashboard.dto.DashboardMeetingResponse;
import com.teamwork.backend.dashboard.dto.DashboardResponse;
import com.teamwork.backend.dashboard.dto.DashboardSectionResponse;
import com.teamwork.backend.dashboard.dto.DashboardTaskResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Nghiệp vụ tổng hợp Dashboard cá nhân và lọc theo nhóm (UC16, FR-23, FR-24, #32).
 */
@Service
public class DashboardService {

	static final int DUE_SOON_DAYS = 3;

	static final int TOP_SECTION_LIMIT = 5;

	private final GroupAccessService groupAccessService;

	private final DashboardQueryRepository dashboardQueryRepository;

	private final Clock clock;

	public DashboardService(GroupAccessService groupAccessService, DashboardQueryRepository dashboardQueryRepository,
			Clock clock) {
		this.groupAccessService = groupAccessService;
		this.dashboardQueryRepository = dashboardQueryRepository;
		this.clock = clock;
	}

	/**
	 * Tổng hợp nhiệm vụ được giao có phân trang, tối đa 5 hạn sắp đến và tối đa 5 lịch họp sắp tới trong phạm vi
	 * các nhóm mà {@code currentUserId} đang tham gia; khi {@code groupId} khác {@code null} thì kiểm tra quyền
	 * thành viên trước khi lọc theo nhóm đó.
	 */
	@Transactional(readOnly = true)
	public DashboardResponse getDashboard(Long currentUserId, Long groupId, int page, int size) {
		if (groupId != null) {
			this.groupAccessService.requireMember(groupId, currentUserId);
		}

		LocalDate dueSoonCutoff = LocalDate.now(this.clock).plusDays(DUE_SOON_DAYS);
		Instant now = Instant.now(this.clock).truncatedTo(ChronoUnit.MICROS);

		PageResponse<DashboardTaskResponse> tasks = loadTasksPage(currentUserId, groupId, page, size);
		DashboardSectionResponse<DashboardTaskResponse> upcomingDeadlines = loadUpcomingDeadlines(currentUserId,
				groupId, dueSoonCutoff, tasks.totalItems());
		DashboardSectionResponse<DashboardMeetingResponse> upcomingMeetings = loadUpcomingMeetings(currentUserId,
				groupId, now);

		return new DashboardResponse(tasks, upcomingDeadlines, upcomingMeetings);
	}

	private PageResponse<DashboardTaskResponse> loadTasksPage(Long currentUserId, Long groupId, int page, int size) {
		long totalTasks = this.dashboardQueryRepository.countAssignedOpenTasks(currentUserId, groupId);
		int totalPages = (totalTasks == 0) ? 0 : Math.toIntExact(Math.ceilDiv(totalTasks, size));
		long offset = (long) page * size;
		if (totalTasks == 0 || offset >= totalTasks) {
			return new PageResponse<>(List.of(), page, size, totalTasks, totalPages);
		}
		List<DashboardTaskResponse> items = this.dashboardQueryRepository
			.findAssignedOpenTasksPage(currentUserId, groupId, offset, size)
			.stream()
			.map(DashboardService::toTaskResponse)
			.toList();
		return new PageResponse<>(items, page, size, totalTasks, totalPages);
	}

	private DashboardSectionResponse<DashboardTaskResponse> loadUpcomingDeadlines(Long currentUserId, Long groupId,
			LocalDate dueSoonCutoff, long totalOpenTasks) {
		if (totalOpenTasks == 0) {
			return new DashboardSectionResponse<>(List.of(), 0);
		}
		long totalDeadlines = this.dashboardQueryRepository.countUpcomingDeadlines(currentUserId, groupId,
				dueSoonCutoff);
		if (totalDeadlines == 0) {
			return new DashboardSectionResponse<>(List.of(), 0);
		}
		List<DashboardTaskResponse> items = this.dashboardQueryRepository
			.findTopUpcomingDeadlines(currentUserId, groupId, dueSoonCutoff, TOP_SECTION_LIMIT)
			.stream()
			.map(DashboardService::toTaskResponse)
			.toList();
		return new DashboardSectionResponse<>(items, totalDeadlines);
	}

	private DashboardSectionResponse<DashboardMeetingResponse> loadUpcomingMeetings(Long currentUserId, Long groupId,
			Instant now) {
		long totalMeetings = this.dashboardQueryRepository.countUpcomingMeetings(currentUserId, groupId, now);
		if (totalMeetings == 0) {
			return new DashboardSectionResponse<>(List.of(), 0);
		}
		List<Long> topIds = this.dashboardQueryRepository.findTopUpcomingMeetingIds(currentUserId, groupId, now,
				TOP_SECTION_LIMIT);
		if (topIds.isEmpty()) {
			return new DashboardSectionResponse<>(List.of(), totalMeetings);
		}

		Map<Long, UpcomingMeetingRow> rowsById = this.dashboardQueryRepository.findUpcomingMeetingRowsByIds(topIds)
			.stream()
			.collect(Collectors.toMap(UpcomingMeetingRow::id, Function.identity()));
		Set<Long> votedMeetingIds = this.dashboardQueryRepository.findVotedMeetingIds(currentUserId, topIds);

		List<DashboardMeetingResponse> items = new ArrayList<>(topIds.size());
		for (Long id : topIds) {
			UpcomingMeetingRow row = rowsById.get(id);
			if (row == null) {
				throw new IllegalStateException("Không tìm thấy thông tin cuộc họp " + id);
			}
			items.add(new DashboardMeetingResponse(
					row.id(),
					row.groupId(),
					row.groupName(),
					row.title(),
					row.status(),
					row.confirmedStartTime(),
					row.confirmedEndTime(),
					row.externalLink(),
					votedMeetingIds.contains(id)));
		}
		return new DashboardSectionResponse<>(items, totalMeetings);
	}

	private static DashboardTaskResponse toTaskResponse(AssignedTaskRow row) {
		return new DashboardTaskResponse(
				row.id(),
				row.title(),
				row.groupId(),
				row.groupName(),
				row.status(),
				row.dueDate());
	}

}
