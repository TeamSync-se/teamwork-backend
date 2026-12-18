package com.teamwork.backend.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

import com.teamwork.backend.common.access.GroupAccessService;
import com.teamwork.backend.common.access.GroupMembership;
import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.dashboard.DashboardQueryRepository.AssignedTaskRow;
import com.teamwork.backend.dashboard.DashboardQueryRepository.UpcomingMeetingRow;
import com.teamwork.backend.dashboard.dto.DashboardMeetingResponse;
import com.teamwork.backend.dashboard.dto.DashboardResponse;
import com.teamwork.backend.dashboard.dto.DashboardTaskResponse;
import com.teamwork.backend.group.GroupRole;
import com.teamwork.backend.meeting.MeetingStatus;
import com.teamwork.backend.task.TaskStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Unit test cho {@link DashboardService} (#32).
 */
@ExtendWith(MockitoExtension.class)
class DashboardServiceTests {

	private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

	/** 00:30 giờ Việt Nam ngày 2026-11-30, tương ứng 17:30 UTC ngày 2026-11-29 (lệch ngày so với UTC). */
	private static final Instant VN_AFTER_MIDNIGHT_INSTANT = Instant.parse("2026-11-29T17:30:00Z");

	private static final LocalDate EXPECTED_DUE_SOON_CUTOFF = LocalDate.of(2026, 12, 3);

	private static final long USER_ID = 1L;

	private static final long GROUP_ID = 10L;

	@Mock
	private GroupAccessService groupAccessService;

	@Mock
	private DashboardQueryRepository dashboardQueryRepository;

	@Test
	void rejectsNonMemberBeforeQueryingDataWhenFilteringByGroup() {
		Clock fixedClock = Clock.fixed(VN_AFTER_MIDNIGHT_INSTANT, VIETNAM_ZONE);
		DashboardService service = new DashboardService(this.groupAccessService, this.dashboardQueryRepository,
				fixedClock);

		given(this.groupAccessService.requireMember(GROUP_ID, USER_ID))
			.willThrow(new BusinessException(CommonErrorCode.NOT_FOUND, "Không tìm thấy nhóm"));

		assertThatThrownBy(() -> service.getDashboard(USER_ID, GROUP_ID, 0, 20))
			.isInstanceOf(BusinessException.class)
			.satisfies((ex) -> {
				BusinessException businessEx = (BusinessException) ex;
				assertThat(businessEx.getErrorCode()).isEqualTo(CommonErrorCode.NOT_FOUND);
				assertThat(businessEx.getMessage()).isEqualTo("Không tìm thấy nhóm");
			});

		verify(this.groupAccessService).requireMember(GROUP_ID, USER_ID);
		verifyNoInteractions(this.dashboardQueryRepository);
	}

	@Test
	void shortCircuitsWhenTaskAndMeetingCountsAreZero() {
		Clock fixedClock = Clock.fixed(VN_AFTER_MIDNIGHT_INSTANT, VIETNAM_ZONE);
		DashboardService service = new DashboardService(this.groupAccessService, this.dashboardQueryRepository,
				fixedClock);

		given(this.dashboardQueryRepository.countAssignedOpenTasks(USER_ID, null)).willReturn(0L);
		given(this.dashboardQueryRepository.countUpcomingMeetings(USER_ID, null, VN_AFTER_MIDNIGHT_INSTANT))
			.willReturn(0L);

		DashboardResponse response = service.getDashboard(USER_ID, null, 0, 20);

		assertThat(response.tasks().items()).isEmpty();
		assertThat(response.tasks().page()).isEqualTo(0);
		assertThat(response.tasks().size()).isEqualTo(20);
		assertThat(response.tasks().totalItems()).isZero();
		assertThat(response.tasks().totalPages()).isZero();
		assertThat(response.upcomingDeadlines().items()).isEmpty();
		assertThat(response.upcomingDeadlines().totalItems()).isZero();
		assertThat(response.upcomingMeetings().items()).isEmpty();
		assertThat(response.upcomingMeetings().totalItems()).isZero();

		verifyNoInteractions(this.groupAccessService);
		verifyNoMoreInteractions(this.dashboardQueryRepository);
	}

	@Test
	void computesPaginationAndVietnamClockCutoffAndLimitsUpcomingDeadlinesToFive() {
		Clock fixedClock = Clock.fixed(VN_AFTER_MIDNIGHT_INSTANT, VIETNAM_ZONE);
		DashboardService service = new DashboardService(this.groupAccessService, this.dashboardQueryRepository,
				fixedClock);

		AssignedTaskRow task1 = new AssignedTaskRow(1L, "Quá hạn VN", GROUP_ID, "Nhóm CNPM", TaskStatus.IN_PROGRESS,
				LocalDate.of(2026, 11, 29));
		AssignedTaskRow task2 = new AssignedTaskRow(2L, "Hạn hôm nay VN", GROUP_ID, "Nhóm CNPM", TaskStatus.TODO,
				LocalDate.of(2026, 11, 30));

		given(this.dashboardQueryRepository.countAssignedOpenTasks(USER_ID, null)).willReturn(5L);
		given(this.dashboardQueryRepository.findAssignedOpenTasksPage(USER_ID, null, 0L, 2))
			.willReturn(List.of(task1, task2));
		given(this.dashboardQueryRepository.countUpcomingDeadlines(USER_ID, null, EXPECTED_DUE_SOON_CUTOFF))
			.willReturn(7L);
		given(this.dashboardQueryRepository.findTopUpcomingDeadlines(USER_ID, null, EXPECTED_DUE_SOON_CUTOFF, 5))
			.willReturn(List.of(task1, task2));
		given(this.dashboardQueryRepository.countUpcomingMeetings(USER_ID, null, VN_AFTER_MIDNIGHT_INSTANT))
			.willReturn(0L);

		DashboardResponse response = service.getDashboard(USER_ID, null, 0, 2);

		assertThat(response.tasks().page()).isEqualTo(0);
		assertThat(response.tasks().size()).isEqualTo(2);
		assertThat(response.tasks().totalItems()).isEqualTo(5L);
		assertThat(response.tasks().totalPages()).isEqualTo(3);
		assertThat(response.tasks().items()).extracting(DashboardTaskResponse::id).containsExactly(1L, 2L);
		assertThat(response.upcomingDeadlines().totalItems()).isEqualTo(7L);
		assertThat(response.upcomingDeadlines().items()).extracting(DashboardTaskResponse::id).containsExactly(1L, 2L);
		verify(this.dashboardQueryRepository).findTopUpcomingDeadlines(USER_ID, null, EXPECTED_DUE_SOON_CUTOFF, 5);
	}

	@Test
	void skipsTaskPageQueryWhenOffsetExceedsTotalItemsEvenForMaxIntegerPage() {
		Clock fixedClock = Clock.fixed(VN_AFTER_MIDNIGHT_INSTANT, VIETNAM_ZONE);
		DashboardService service = new DashboardService(this.groupAccessService, this.dashboardQueryRepository,
				fixedClock);

		given(this.dashboardQueryRepository.countAssignedOpenTasks(USER_ID, null)).willReturn(5L);
		given(this.dashboardQueryRepository.countUpcomingDeadlines(USER_ID, null, EXPECTED_DUE_SOON_CUTOFF))
			.willReturn(0L);
		given(this.dashboardQueryRepository.countUpcomingMeetings(USER_ID, null, VN_AFTER_MIDNIGHT_INSTANT))
			.willReturn(0L);

		DashboardResponse response = service.getDashboard(USER_ID, null, Integer.MAX_VALUE, 100);

		assertThat(response.tasks().items()).isEmpty();
		assertThat(response.tasks().page()).isEqualTo(Integer.MAX_VALUE);
		assertThat(response.tasks().size()).isEqualTo(100);
		assertThat(response.tasks().totalItems()).isEqualTo(5L);
		assertThat(response.tasks().totalPages()).isEqualTo(1);
		verify(this.dashboardQueryRepository, never())
			.findAssignedOpenTasksPage(anyLong(), isNull(), anyLong(), anyInt());
	}

	@Test
	void preservesTopMeetingOrderFromRepositoryAndMapsHasMyVote() {
		Clock fixedClock = Clock.fixed(VN_AFTER_MIDNIGHT_INSTANT, VIETNAM_ZONE);
		DashboardService service = new DashboardService(this.groupAccessService, this.dashboardQueryRepository,
				fixedClock);

		given(this.groupAccessService.requireMember(GROUP_ID, USER_ID))
			.willReturn(new GroupMembership(GROUP_ID, USER_ID, GroupRole.LEADER));
		given(this.dashboardQueryRepository.countAssignedOpenTasks(USER_ID, GROUP_ID)).willReturn(0L);
		given(this.dashboardQueryRepository.countUpcomingMeetings(USER_ID, GROUP_ID, VN_AFTER_MIDNIGHT_INSTANT))
			.willReturn(7L);

		UpcomingMeetingRow row11 = new UpcomingMeetingRow(11L, GROUP_ID, "Nhóm CNPM", "Họp 11",
				MeetingStatus.CONFIRMED, Instant.parse("2026-12-02T07:00:00Z"),
				Instant.parse("2026-12-02T08:00:00Z"), "https://meet.google.com/11");
		UpcomingMeetingRow row12 = new UpcomingMeetingRow(12L, GROUP_ID, "Nhóm CNPM", "Họp 12",
				MeetingStatus.VOTING, null, null, null);
		UpcomingMeetingRow row20 = new UpcomingMeetingRow(20L, GROUP_ID, "Nhóm CNPM", "Họp 20",
				MeetingStatus.VOTING, null, null, null);
		UpcomingMeetingRow row25 = new UpcomingMeetingRow(25L, GROUP_ID, "Nhóm CNPM", "Họp 25",
				MeetingStatus.CONFIRMED, Instant.parse("2026-12-01T09:00:00Z"),
				Instant.parse("2026-12-01T10:00:00Z"), null);
		UpcomingMeetingRow row30 = new UpcomingMeetingRow(30L, GROUP_ID, "Nhóm CNPM", "Họp 30",
				MeetingStatus.VOTING, null, null, "https://meet.google.com/30");

		given(this.dashboardQueryRepository.findTopUpcomingMeetings(USER_ID, GROUP_ID, VN_AFTER_MIDNIGHT_INSTANT, 5))
			.willReturn(List.of(row30, row12, row25, row11, row20));
		given(this.dashboardQueryRepository.findVotedMeetingIds(USER_ID, List.of(30L, 12L, 25L, 11L, 20L)))
			.willReturn(Set.of(12L, 20L));

		DashboardResponse response = service.getDashboard(USER_ID, GROUP_ID, 0, 20);

		assertThat(response.upcomingMeetings().totalItems()).isEqualTo(7L);
		assertThat(response.upcomingMeetings().items())
			.extracting(DashboardMeetingResponse::id)
			.containsExactly(30L, 12L, 25L, 11L, 20L);
		assertThat(response.upcomingMeetings().items())
			.extracting(DashboardMeetingResponse::hasMyVote)
			.containsExactly(false, true, false, false, true);
	}

	@Test
	void returnsEmptyMeetingsGracefullyWhenRowsDisappearBetweenCountAndFetch() {
		Clock fixedClock = Clock.fixed(VN_AFTER_MIDNIGHT_INSTANT, VIETNAM_ZONE);
		DashboardService service = new DashboardService(this.groupAccessService, this.dashboardQueryRepository,
				fixedClock);

		given(this.dashboardQueryRepository.countAssignedOpenTasks(USER_ID, null)).willReturn(0L);
		given(this.dashboardQueryRepository.countUpcomingMeetings(USER_ID, null, VN_AFTER_MIDNIGHT_INSTANT))
			.willReturn(2L);
		given(this.dashboardQueryRepository.findTopUpcomingMeetings(USER_ID, null, VN_AFTER_MIDNIGHT_INSTANT, 5))
			.willReturn(List.of());

		DashboardResponse response = service.getDashboard(USER_ID, null, 0, 20);

		assertThat(response.upcomingMeetings().items()).isEmpty();
		assertThat(response.upcomingMeetings().totalItems()).isZero();
		verifyNoMoreInteractions(this.dashboardQueryRepository);
	}

}
