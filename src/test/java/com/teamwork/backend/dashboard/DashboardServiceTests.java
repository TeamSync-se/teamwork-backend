package com.teamwork.backend.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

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
import com.teamwork.backend.group.GroupMemberRepository;
import com.teamwork.backend.group.GroupRole;
import com.teamwork.backend.group.dto.GroupResponse;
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

	private static final long USER_ID = 1L;

	private static final long GROUP_ID = 10L;

	@Mock
	private GroupAccessService groupAccessService;

	@Mock
	private GroupMemberRepository groupMemberRepository;

	@Mock
	private DashboardQueryRepository dashboardQueryRepository;

	@Test
	void rejectsNonMemberBeforeQueryingDataWhenFilteringByGroup() {
		Clock fixedClock = Clock.fixed(VN_AFTER_MIDNIGHT_INSTANT, VIETNAM_ZONE);
		DashboardService service = new DashboardService(this.groupAccessService, this.groupMemberRepository,
				this.dashboardQueryRepository, fixedClock);

		given(this.groupAccessService.requireMember(GROUP_ID, USER_ID))
			.willThrow(new BusinessException(CommonErrorCode.NOT_FOUND, "Không tìm thấy nhóm"));

		assertThatThrownBy(() -> service.getDashboard(USER_ID, GROUP_ID))
			.isInstanceOf(BusinessException.class)
			.satisfies((ex) -> {
				BusinessException businessEx = (BusinessException) ex;
				assertThat(businessEx.getErrorCode()).isEqualTo(CommonErrorCode.NOT_FOUND);
				assertThat(businessEx.getMessage()).isEqualTo("Không tìm thấy nhóm");
			});

		verify(this.groupAccessService).requireMember(GROUP_ID, USER_ID);
		verifyNoInteractions(this.groupMemberRepository, this.dashboardQueryRepository);
	}

	@Test
	void returnsEmptyListsWithoutQueryingTasksOrMeetingsWhenUserHasNoGroups() {
		Clock fixedClock = Clock.fixed(VN_AFTER_MIDNIGHT_INSTANT, VIETNAM_ZONE);
		DashboardService service = new DashboardService(this.groupAccessService, this.groupMemberRepository,
				this.dashboardQueryRepository, fixedClock);

		given(this.groupMemberRepository.findGroupsOfUser(USER_ID)).willReturn(List.of());

		DashboardResponse response = service.getDashboard(USER_ID, null);

		assertThat(response.selectedGroupId()).isNull();
		assertThat(response.groups()).isEmpty();
		assertThat(response.assignedTasks()).isEmpty();
		assertThat(response.upcomingDeadlines()).isEmpty();
		assertThat(response.upcomingMeetings()).isEmpty();

		verifyNoInteractions(this.groupAccessService, this.dashboardQueryRepository);
	}

	@Test
	void computesOverdueAndUpcomingDeadlinesUsingVietnamClockBoundary() {
		Clock fixedClock = Clock.fixed(VN_AFTER_MIDNIGHT_INSTANT, VIETNAM_ZONE);
		DashboardService service = new DashboardService(this.groupAccessService, this.groupMemberRepository,
				this.dashboardQueryRepository, fixedClock);

		GroupResponse group = new GroupResponse(GROUP_ID, "Nhóm CNPM", null, GroupRole.MEMBER, 3,
				Instant.parse("2026-11-20T08:00:00Z"));
		given(this.groupMemberRepository.findGroupsOfUser(USER_ID)).willReturn(List.of(group));

		AssignedTaskRow overdueTask = new AssignedTaskRow(1L, GROUP_ID, "Nhóm CNPM", "Quá hạn VN", null,
				LocalDate.of(2026, 11, 29), TaskStatus.IN_PROGRESS);
		AssignedTaskRow dueTodayTask = new AssignedTaskRow(2L, GROUP_ID, "Nhóm CNPM", "Hạn hôm nay VN", "Mô tả",
				LocalDate.of(2026, 11, 30), TaskStatus.TODO);
		AssignedTaskRow duePlus3Task = new AssignedTaskRow(3L, GROUP_ID, "Nhóm CNPM", "Hạn +3 ngày", null,
				LocalDate.of(2026, 12, 3), TaskStatus.TODO);
		AssignedTaskRow duePlus4Task = new AssignedTaskRow(4L, GROUP_ID, "Nhóm CNPM", "Hạn +4 ngày", null,
				LocalDate.of(2026, 12, 4), TaskStatus.TODO);

		given(this.dashboardQueryRepository.findAssignedOpenTasks(USER_ID, null))
			.willReturn(List.of(overdueTask, dueTodayTask, duePlus3Task, duePlus4Task));
		given(this.dashboardQueryRepository.findUpcomingMeetings(USER_ID, null, VN_AFTER_MIDNIGHT_INSTANT))
			.willReturn(List.of());

		DashboardResponse response = service.getDashboard(USER_ID, null);

		assertThat(response.assignedTasks()).extracting(DashboardTaskResponse::id).containsExactly(1L, 2L, 3L, 4L);
		assertThat(response.assignedTasks())
			.extracting(DashboardTaskResponse::isOverdue)
			.containsExactly(true, false, false, false);
		assertThat(response.upcomingDeadlines()).extracting(DashboardTaskResponse::id).containsExactly(1L, 2L, 3L);
		assertThat(response.upcomingDeadlines())
			.extracting(DashboardTaskResponse::isOverdue)
			.containsExactly(true, false, false);
	}

	@Test
	void ordersConfirmedMeetingsBeforeVotingMeetingsDeterministically() {
		Clock fixedClock = Clock.fixed(VN_AFTER_MIDNIGHT_INSTANT, VIETNAM_ZONE);
		DashboardService service = new DashboardService(this.groupAccessService, this.groupMemberRepository,
				this.dashboardQueryRepository, fixedClock);

		given(this.groupAccessService.requireMember(GROUP_ID, USER_ID))
			.willReturn(new GroupMembership(GROUP_ID, USER_ID, GroupRole.LEADER));
		GroupResponse group = new GroupResponse(GROUP_ID, "Nhóm CNPM", null, GroupRole.LEADER, 3,
				Instant.parse("2026-11-20T08:00:00Z"));
		given(this.groupMemberRepository.findGroupsOfUser(USER_ID)).willReturn(List.of(group));
		given(this.dashboardQueryRepository.findAssignedOpenTasks(USER_ID, GROUP_ID)).willReturn(List.of());

		UpcomingMeetingRow votingLater = new UpcomingMeetingRow(
				30L,
				GROUP_ID,
				"Nhóm CNPM",
				"Bình chọn sau",
				MeetingStatus.VOTING,
				null,
				null,
				null,
				Instant.parse("2026-12-03T02:00:00Z"),
				Instant.parse("2026-11-29T08:00:00Z"));
		UpcomingMeetingRow confirmedLater = new UpcomingMeetingRow(
				12L,
				GROUP_ID,
				"Nhóm CNPM",
				"Đã chốt sau",
				MeetingStatus.CONFIRMED,
				Instant.parse("2026-12-02T07:00:00Z"),
				Instant.parse("2026-12-02T08:00:00Z"),
				"https://meet.google.com/later",
				Instant.parse("2026-12-01T01:00:00Z"),
				Instant.parse("2026-11-29T01:00:00Z"));
		UpcomingMeetingRow confirmedTieHigherId = new UpcomingMeetingRow(
				15L,
				GROUP_ID,
				"Nhóm CNPM",
				"Đã chốt cùng giờ id lớn",
				MeetingStatus.CONFIRMED,
				Instant.parse("2026-12-01T07:00:00Z"),
				Instant.parse("2026-12-01T08:00:00Z"),
				null,
				Instant.parse("2026-11-30T01:00:00Z"),
				Instant.parse("2026-11-28T01:00:00Z"));
		UpcomingMeetingRow confirmedTieLowerId = new UpcomingMeetingRow(
				11L,
				GROUP_ID,
				"Nhóm CNPM",
				"Đã chốt cùng giờ id nhỏ",
				MeetingStatus.CONFIRMED,
				Instant.parse("2026-12-01T07:00:00Z"),
				Instant.parse("2026-12-01T08:00:00Z"),
				"https://meet.google.com/first",
				Instant.parse("2026-12-01T02:00:00Z"),
				Instant.parse("2026-11-29T02:00:00Z"));
		UpcomingMeetingRow votingEarlier = new UpcomingMeetingRow(
				25L,
				GROUP_ID,
				"Nhóm CNPM",
				"Bình chọn sớm",
				MeetingStatus.VOTING,
				null,
				null,
				null,
				Instant.parse("2026-12-01T09:00:00Z"),
				Instant.parse("2026-11-29T10:00:00Z"));
		UpcomingMeetingRow votingSameSlotEarlierCreated = new UpcomingMeetingRow(
				28L,
				GROUP_ID,
				"Nhóm CNPM",
				"Bình chọn cùng slot nhưng tạo trước",
				MeetingStatus.VOTING,
				null,
				null,
				null,
				Instant.parse("2026-12-01T09:00:00Z"),
				Instant.parse("2026-11-29T07:00:00Z"));
		UpcomingMeetingRow votingSameSlotSameCreatedLowerId = new UpcomingMeetingRow(
				22L,
				GROUP_ID,
				"Nhóm CNPM",
				"Bình chọn cùng slot cùng giờ tạo id nhỏ",
				MeetingStatus.VOTING,
				null,
				null,
				null,
				Instant.parse("2026-12-01T09:00:00Z"),
				Instant.parse("2026-11-29T10:00:00Z"));
		UpcomingMeetingRow votingNoSlot = new UpcomingMeetingRow(
				20L,
				GROUP_ID,
				"Nhóm CNPM",
				"Bình chọn chưa có slot",
				MeetingStatus.VOTING,
				null,
				null,
				null,
				null,
				Instant.parse("2026-11-29T05:00:00Z"));

		given(this.dashboardQueryRepository.findUpcomingMeetings(USER_ID, GROUP_ID, VN_AFTER_MIDNIGHT_INSTANT))
			.willReturn(List.of(votingLater, confirmedLater, confirmedTieHigherId, votingNoSlot,
					votingSameSlotSameCreatedLowerId, confirmedTieLowerId, votingEarlier,
					votingSameSlotEarlierCreated));
		given(this.dashboardQueryRepository.findVotedMeetingIds(
				USER_ID, List.of(11L, 15L, 12L, 28L, 22L, 25L, 30L, 20L)))
			.willReturn(Set.of(11L, 25L));

		DashboardResponse response = service.getDashboard(USER_ID, GROUP_ID);

		assertThat(response.selectedGroupId()).isEqualTo(GROUP_ID);
		assertThat(response.upcomingMeetings())
			.extracting(DashboardMeetingResponse::id)
			.containsExactly(11L, 15L, 12L, 28L, 22L, 25L, 30L, 20L);
		assertThat(response.upcomingMeetings())
			.extracting(DashboardMeetingResponse::hasMyVote)
			.containsExactly(true, false, false, false, false, true, false, false);
	}

}
