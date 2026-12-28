package com.teamwork.backend.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import com.teamwork.backend.common.access.GroupAccessService;
import com.teamwork.backend.common.access.GroupMembership;
import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.dashboard.MemberTaskStatsQueryRepository.AssigneeTaskCountsRow;
import com.teamwork.backend.dashboard.MemberTaskStatsQueryRepository.GroupMemberRow;
import com.teamwork.backend.dashboard.dto.GroupMemberTaskStatsResponse;
import com.teamwork.backend.dashboard.dto.MemberTaskStatsResponse;
import com.teamwork.backend.group.GroupRole;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Unit test cho {@link MemberTaskStatsService} (#41).
 */
@ExtendWith(MockitoExtension.class)
class MemberTaskStatsServiceTests {

	private static final long GROUP_ID = 10L;

	private static final long CALLER_ID = 1L;

	/** 18:30Z ngày 2026-11-29 = 01:30+07:00 ngày 2026-11-30 (giao ngày khác với UTC). */
	private static final Instant UTC_VN_DATE_CROSSOVER = Instant.parse("2026-11-29T18:30:00Z");

	private static final LocalDate EXPECTED_VN_TODAY = LocalDate.of(2026, 11, 30);

	@Mock
	private GroupAccessService groupAccessService;

	@Mock
	private MemberTaskStatsQueryRepository queryRepository;

	@Test
	void rejectsNonMemberBeforeQueryingData() {
		Clock utcClock = Clock.fixed(UTC_VN_DATE_CROSSOVER, ZoneOffset.UTC);
		MemberTaskStatsService service = new MemberTaskStatsService(this.groupAccessService, this.queryRepository,
				utcClock);

		given(this.groupAccessService.requireMember(GROUP_ID, CALLER_ID))
			.willThrow(new BusinessException(CommonErrorCode.NOT_FOUND, "Không tìm thấy nhóm"));

		assertThatThrownBy(() -> service.getMemberTaskStats(GROUP_ID, CALLER_ID))
			.isInstanceOf(BusinessException.class)
			.satisfies((ex) -> {
				BusinessException businessEx = (BusinessException) ex;
				assertThat(businessEx.getErrorCode()).isEqualTo(CommonErrorCode.NOT_FOUND);
				assertThat(businessEx.getMessage()).isEqualTo("Không tìm thấy nhóm");
			});

		verify(this.groupAccessService).requireMember(GROUP_ID, CALLER_ID);
		verifyNoInteractions(this.queryRepository);
	}

	@Test
	void derivesVietnamTodayEvenWhenClockUsesUtcZone() {
		Clock utcClock = Clock.fixed(UTC_VN_DATE_CROSSOVER, ZoneOffset.UTC);
		MemberTaskStatsService service = new MemberTaskStatsService(this.groupAccessService, this.queryRepository,
				utcClock);

		given(this.groupAccessService.requireMember(GROUP_ID, CALLER_ID))
			.willReturn(new GroupMembership(GROUP_ID, CALLER_ID, GroupRole.LEADER));
		given(this.queryRepository.findOrderedMembers(GROUP_ID)).willReturn(List.of());
		given(this.queryRepository.aggregateTaskStatsByAssignee(GROUP_ID, EXPECTED_VN_TODAY)).willReturn(List.of());

		service.getMemberTaskStats(GROUP_ID, CALLER_ID);

		verify(this.queryRepository).aggregateTaskStatsByAssignee(GROUP_ID, EXPECTED_VN_TODAY);
	}

	@Test
	void returnsZeroSummaryAndMembersWhenGroupHasNoTasks() {
		Clock utcClock = Clock.fixed(UTC_VN_DATE_CROSSOVER, ZoneOffset.UTC);
		MemberTaskStatsService service = new MemberTaskStatsService(this.groupAccessService, this.queryRepository,
				utcClock);

		given(this.groupAccessService.requireMember(GROUP_ID, CALLER_ID))
			.willReturn(new GroupMembership(GROUP_ID, CALLER_ID, GroupRole.MEMBER));
		given(this.queryRepository.findOrderedMembers(GROUP_ID)).willReturn(List.of(
				new GroupMemberRow(1L, "Nguyễn Minh Tuấn", GroupRole.LEADER),
				new GroupMemberRow(2L, "Phạm Đức An", GroupRole.MEMBER)));
		given(this.queryRepository.aggregateTaskStatsByAssignee(GROUP_ID, EXPECTED_VN_TODAY)).willReturn(List.of());

		GroupMemberTaskStatsResponse response = service.getMemberTaskStats(GROUP_ID, CALLER_ID);

		assertThat(response.groupId()).isEqualTo(GROUP_ID);
		assertThat(response.summary().totalTasks()).isZero();
		assertThat(response.summary().todoCount()).isZero();
		assertThat(response.summary().inProgressCount()).isZero();
		assertThat(response.summary().doneCount()).isZero();
		assertThat(response.summary().overdueCount()).isZero();
		assertThat(response.members()).containsExactly(
				new MemberTaskStatsResponse(1L, "Nguyễn Minh Tuấn", GroupRole.LEADER, 0L, 0L, 0L, 0L, 0L),
				new MemberTaskStatsResponse(2L, "Phạm Đức An", GroupRole.MEMBER, 0L, 0L, 0L, 0L, 0L));
	}

	@Test
	void keepsRemovedMemberTasksInSummaryWhileExcludingFromMembers() {
		Clock utcClock = Clock.fixed(UTC_VN_DATE_CROSSOVER, ZoneOffset.UTC);
		MemberTaskStatsService service = new MemberTaskStatsService(this.groupAccessService, this.queryRepository,
				utcClock);

		given(this.groupAccessService.requireMember(GROUP_ID, CALLER_ID))
			.willReturn(new GroupMembership(GROUP_ID, CALLER_ID, GroupRole.LEADER));
		given(this.queryRepository.findOrderedMembers(GROUP_ID)).willReturn(List.of(
				new GroupMemberRow(1L, "Trưởng nhóm", GroupRole.LEADER),
				new GroupMemberRow(2L, "Thành viên chưa có việc", GroupRole.MEMBER)));
		given(this.queryRepository.aggregateTaskStatsByAssignee(GROUP_ID, EXPECTED_VN_TODAY)).willReturn(List.of(
				new AssigneeTaskCountsRow(1L, 1L, 2L, 3L, 1L),
				new AssigneeTaskCountsRow(99L, 2L, 1L, 4L, 2L)));

		GroupMemberTaskStatsResponse response = service.getMemberTaskStats(GROUP_ID, CALLER_ID);

		assertThat(response.summary().todoCount()).isEqualTo(3L);
		assertThat(response.summary().inProgressCount()).isEqualTo(3L);
		assertThat(response.summary().doneCount()).isEqualTo(7L);
		assertThat(response.summary().overdueCount()).isEqualTo(3L);
		assertThat(response.summary().totalTasks()).isEqualTo(13L);
		assertThat(response.members()).containsExactly(
				new MemberTaskStatsResponse(1L, "Trưởng nhóm", GroupRole.LEADER, 6L, 1L, 2L, 3L, 1L),
				new MemberTaskStatsResponse(2L, "Thành viên chưa có việc", GroupRole.MEMBER, 0L, 0L, 0L, 0L, 0L));
	}

}
