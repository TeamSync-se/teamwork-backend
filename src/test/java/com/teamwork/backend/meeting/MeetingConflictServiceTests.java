package com.teamwork.backend.meeting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;

import com.teamwork.backend.common.access.GroupAccessService;
import com.teamwork.backend.common.access.GroupMembership;
import com.teamwork.backend.group.GroupRole;
import com.teamwork.backend.meeting.dto.CheckMeetingConflictsRequest;
import com.teamwork.backend.meeting.dto.MeetingConflictCheckResponse;
import com.teamwork.backend.meeting.dto.MeetingConflictItemResponse;
import com.teamwork.backend.meeting.dto.MeetingConflictsResponse;
import com.teamwork.backend.meeting.dto.MeetingUserSummaryResponse;
import com.teamwork.backend.meeting.dto.TimeSlotRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class MeetingConflictServiceTests {

	private static final Long GROUP_ID = 3L;

	private static final Long MEETING_ID = 10L;

	private static final Long CURRENT_USER_ID = 1L;

	private static final Instant NOW = Instant.parse("2026-11-26T07:00:00Z");

	private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

	@Mock
	private MeetingRepository meetingRepository;

	@Mock
	private MeetingTimeSlotRepository slotRepository;

	@Mock
	private MeetingParticipantRepository participantRepository;

	@Mock
	private GroupAccessService groupAccessService;

	private MeetingConflictService meetingConflictService;

	@BeforeEach
	void setUp() {
		this.meetingConflictService = new MeetingConflictService(this.meetingRepository, this.slotRepository,
				this.participantRepository, this.groupAccessService, FIXED_CLOCK);
	}

	@Test
	void checkPlannedConflictsQueriesOnceAcrossTwentySlotsAndPreservesRequestOrderAndHalfOpenOverlap() {
		given(this.groupAccessService.requireMember(GROUP_ID, CURRENT_USER_ID))
			.willReturn(new GroupMembership(GROUP_ID, CURRENT_USER_ID, GroupRole.MEMBER));
		given(this.groupAccessService.filterMemberIds(GROUP_ID, Set.of(2L, 3L))).willReturn(Set.of(2L, 3L));

		// Gửi 20 khung giờ với khung 0 nằm cuối ngày, khung 19 nằm đầu ngày để kiểm tra min/max và giữ nguyên thứ tự
		List<TimeSlotRequest> slots = IntStream.range(0, 20)
			.mapToObj((i) -> {
				int hour = 19 - i;
				return new TimeSlotRequest(
						OffsetDateTime.parse("2026-11-28T%02d:00:00Z".formatted(hour)),
						OffsetDateTime.parse("2026-11-28T%02d:30:00Z".formatted(hour)));
			})
			.toList();

		// Tạo 2 ứng viên: một chạm biên đúng 01:00 (của khung hour=1, i=18) -> không trùng;
		// một trùng hour=19 (i=0) [19:00, 19:30)
		MeetingRepository.ConfirmedParticipantScheduleRow touchingBoundary = mockRangeOnlyRow("2026-11-28T00:30:00Z",
				"2026-11-28T01:00:00Z");
		MeetingRepository.ConfirmedParticipantScheduleRow overlapping = mockRow(3L, "Trần Thái Bình", 21L,
				"Họp trùng", "2026-11-28T19:15:00Z", "2026-11-28T20:00:00Z");
		given(this.meetingRepository.findOverlappingConfirmedSchedules(eq(GROUP_ID), anyCollection(), eq(NOW),
				any(Instant.class), any(Instant.class)))
			.willReturn(List.of(touchingBoundary, overlapping));

		MeetingConflictCheckResponse response = this.meetingConflictService.checkPlannedConflicts(GROUP_ID,
				CURRENT_USER_ID, new CheckMeetingConflictsRequest(List.of(2L, 3L, 2L), slots));

		@SuppressWarnings("unchecked")
		ArgumentCaptor<Collection<Long>> userIdsCaptor = ArgumentCaptor.forClass(Collection.class);
		ArgumentCaptor<Instant> minStartCaptor = ArgumentCaptor.forClass(Instant.class);
		ArgumentCaptor<Instant> maxEndCaptor = ArgumentCaptor.forClass(Instant.class);
		verify(this.meetingRepository).findOverlappingConfirmedSchedules(eq(GROUP_ID), userIdsCaptor.capture(), eq(NOW),
				minStartCaptor.capture(), maxEndCaptor.capture());

		assertThat(userIdsCaptor.getValue()).containsExactlyInAnyOrder(1L, 2L, 3L);
		assertThat(minStartCaptor.getValue()).isEqualTo(Instant.parse("2026-11-28T00:00:00Z"));
		assertThat(maxEndCaptor.getValue()).isEqualTo(Instant.parse("2026-11-28T19:30:00Z"));

		assertThat(response.hasConflicts()).isTrue();
		assertThat(response.timeSlots()).hasSize(20);
		assertThat(response.timeSlots().get(0).slotIndex()).isZero();
		assertThat(response.timeSlots().get(0).startTime()).isEqualTo(Instant.parse("2026-11-28T19:00:00Z"));
		assertThat(response.timeSlots().get(0).hasConflict()).isTrue();
		assertThat(response.timeSlots().get(0).conflicts()).containsExactly(new MeetingConflictItemResponse(
				new MeetingUserSummaryResponse(3L, "Trần Thái Bình"), 21L, "Họp trùng",
				Instant.parse("2026-11-28T19:15:00Z"), Instant.parse("2026-11-28T20:00:00Z")));

		// Slot i=18 [01:00, 01:30) chạm biên [00:30, 01:00) -> không trùng
		assertThat(response.timeSlots().get(18).slotIndex()).isEqualTo(18);
		assertThat(response.timeSlots().get(18).hasConflict()).isFalse();
		assertThat(response.timeSlots().get(18).conflicts()).isEmpty();
	}

	@Test
	void getMeetingConflictsQueriesOnceOnlyOverCheckableFutureSlotsForVotingMeeting() {
		Meeting votingMeeting = new Meeting(GROUP_ID, CURRENT_USER_ID, "Họp đang bình chọn", null, null, NOW);
		ReflectionTestUtils.setField(votingMeeting, "id", MEETING_ID);
		MeetingTimeSlot pastSlot = slotWithId(100L, "2026-11-26T05:00:00Z", "2026-11-26T06:00:00Z");
		MeetingTimeSlot endingNowSlot = slotWithId(101L, "2026-11-26T06:00:00Z", "2026-11-26T07:00:00Z");
		MeetingTimeSlot ongoingSlot = slotWithId(102L, "2026-11-26T06:30:00Z", "2026-11-26T07:30:00Z");
		MeetingTimeSlot futureSlot = slotWithId(103L, "2026-11-28T02:00:00Z", "2026-11-28T03:00:00Z");

		given(this.groupAccessService.requireMember(GROUP_ID, CURRENT_USER_ID))
			.willReturn(new GroupMembership(GROUP_ID, CURRENT_USER_ID, GroupRole.MEMBER));
		given(this.meetingRepository.findByIdAndGroupId(MEETING_ID, GROUP_ID)).willReturn(Optional.of(votingMeeting));
		given(this.slotRepository.findByMeetingIdOrderByStartTimeAscEndTimeAscIdAsc(MEETING_ID))
			.willReturn(List.of(pastSlot, endingNowSlot, ongoingSlot, futureSlot));
		given(this.participantRepository.findByMeetingId(MEETING_ID))
			.willReturn(List.of(new MeetingParticipant(MEETING_ID, 2L), new MeetingParticipant(MEETING_ID, 99L)));
		given(this.groupAccessService.filterMemberIds(GROUP_ID, Set.of(2L, 99L))).willReturn(Set.of(2L));
		given(this.meetingRepository.findOverlappingConfirmedSchedulesExcluding(eq(GROUP_ID), eq(MEETING_ID),
				anyCollection(), eq(NOW), any(Instant.class), any(Instant.class)))
			.willReturn(List.of());

		MeetingConflictsResponse response = this.meetingConflictService.getMeetingConflicts(GROUP_ID, MEETING_ID,
				CURRENT_USER_ID);

		@SuppressWarnings("unchecked")
		ArgumentCaptor<Collection<Long>> userIdsCaptor = ArgumentCaptor.forClass(Collection.class);
		ArgumentCaptor<Instant> minStartCaptor = ArgumentCaptor.forClass(Instant.class);
		ArgumentCaptor<Instant> maxEndCaptor = ArgumentCaptor.forClass(Instant.class);
		verify(this.meetingRepository).findOverlappingConfirmedSchedulesExcluding(eq(GROUP_ID), eq(MEETING_ID),
				userIdsCaptor.capture(), eq(NOW), minStartCaptor.capture(), maxEndCaptor.capture());

		assertThat(userIdsCaptor.getValue()).containsExactly(2L);
		// Chỉ gom trên ongoingSlot (06:30..07:30) và futureSlot (02:00..03:00 ngày 28), bỏ qua past & endingNow
		assertThat(minStartCaptor.getValue()).isEqualTo(Instant.parse("2026-11-26T06:30:00Z"));
		assertThat(maxEndCaptor.getValue()).isEqualTo(Instant.parse("2026-11-28T03:00:00Z"));
		assertThat(response.hasConflicts()).isFalse();
		assertThat(response.timeSlots()).hasSize(4);
	}

	@Test
	void getMeetingConflictsSkipsConflictQueryWhenNoActiveParticipantsOrAllSlotsEnded() {
		Meeting votingMeeting = new Meeting(GROUP_ID, CURRENT_USER_ID, "Họp cũ", null, null, NOW);
		ReflectionTestUtils.setField(votingMeeting, "id", MEETING_ID);
		MeetingTimeSlot endingNowSlot = slotWithId(101L, "2026-11-26T06:00:00Z", "2026-11-26T07:00:00Z");

		given(this.groupAccessService.requireMember(GROUP_ID, CURRENT_USER_ID))
			.willReturn(new GroupMembership(GROUP_ID, CURRENT_USER_ID, GroupRole.MEMBER));
		given(this.meetingRepository.findByIdAndGroupId(MEETING_ID, GROUP_ID)).willReturn(Optional.of(votingMeeting));
		given(this.slotRepository.findByMeetingIdOrderByStartTimeAscEndTimeAscIdAsc(MEETING_ID))
			.willReturn(List.of(endingNowSlot));
		given(this.participantRepository.findByMeetingId(MEETING_ID))
			.willReturn(List.of(new MeetingParticipant(MEETING_ID, 2L)));
		given(this.groupAccessService.filterMemberIds(GROUP_ID, Set.of(2L))).willReturn(Set.of(2L));

		MeetingConflictsResponse allEnded = this.meetingConflictService.getMeetingConflicts(GROUP_ID, MEETING_ID,
				CURRENT_USER_ID);
		assertThat(allEnded.hasConflicts()).isFalse();
		assertThat(allEnded.timeSlots()).hasSize(1);
		assertThat(allEnded.timeSlots().getFirst().hasConflict()).isFalse();
		assertThat(allEnded.timeSlots().getFirst().conflicts()).isEmpty();

		// Không còn thành viên nào trong nhóm
		MeetingTimeSlot futureSlot = slotWithId(102L, "2026-11-28T02:00:00Z", "2026-11-28T03:00:00Z");
		given(this.slotRepository.findByMeetingIdOrderByStartTimeAscEndTimeAscIdAsc(MEETING_ID))
			.willReturn(List.of(futureSlot));
		given(this.groupAccessService.filterMemberIds(GROUP_ID, Set.of(2L))).willReturn(Set.of());

		MeetingConflictsResponse noMembers = this.meetingConflictService.getMeetingConflicts(GROUP_ID, MEETING_ID,
				CURRENT_USER_ID);
		assertThat(noMembers.hasConflicts()).isFalse();
		assertThat(noMembers.timeSlots()).hasSize(1);
		assertThat(noMembers.timeSlots().getFirst().hasConflict()).isFalse();

		verify(this.meetingRepository, never()).findOverlappingConfirmedSchedulesExcluding(anyLong(), anyLong(),
				anyCollection(), any(Instant.class), any(Instant.class), any(Instant.class));
	}

	@Test
	void getMeetingConflictsThrowsIllegalStateExceptionWhenConfirmedMeetingDataIsInconsistent() {
		Meeting missingConfirmedSlotId = new Meeting(GROUP_ID, CURRENT_USER_ID, "Họp lỗi", null, null, NOW);
		ReflectionTestUtils.setField(missingConfirmedSlotId, "id", MEETING_ID);
		ReflectionTestUtils.setField(missingConfirmedSlotId, "status", MeetingStatus.CONFIRMED);

		given(this.groupAccessService.requireMember(GROUP_ID, CURRENT_USER_ID))
			.willReturn(new GroupMembership(GROUP_ID, CURRENT_USER_ID, GroupRole.MEMBER));
		given(this.meetingRepository.findByIdAndGroupId(MEETING_ID, GROUP_ID))
			.willReturn(Optional.of(missingConfirmedSlotId));

		assertThatThrownBy(
				() -> this.meetingConflictService.getMeetingConflicts(GROUP_ID, MEETING_ID, CURRENT_USER_ID))
			.isInstanceOf(IllegalStateException.class);

		Meeting missingSlotRow = new Meeting(GROUP_ID, CURRENT_USER_ID, "Họp lỗi 2", null, null, NOW);
		ReflectionTestUtils.setField(missingSlotRow, "id", MEETING_ID);
		missingSlotRow.confirm(999L, null, NOW);
		given(this.meetingRepository.findByIdAndGroupId(MEETING_ID, GROUP_ID))
			.willReturn(Optional.of(missingSlotRow));
		given(this.slotRepository.findByIdAndMeetingId(999L, MEETING_ID)).willReturn(Optional.empty());

		assertThatThrownBy(
				() -> this.meetingConflictService.getMeetingConflicts(GROUP_ID, MEETING_ID, CURRENT_USER_ID))
			.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void conflictItemComparatorFollowsAllFiveStableSortKeysWithVietnameseCollation() {
		MeetingConflictItemResponse laterStart = item(1L, "An", 1L, "2026-11-28T03:00:00Z", "2026-11-28T04:00:00Z");
		MeetingConflictItemResponse longerEnd = item(1L, "An", 1L, "2026-11-28T02:00:00Z", "2026-11-28T05:00:00Z");
		MeetingConflictItemResponse vietnameseDStroke = item(1L, "Đặng Văn A", 1L, "2026-11-28T02:00:00Z",
				"2026-11-28T03:00:00Z");
		MeetingConflictItemResponse vietnameseD = item(9L, "Dũng Văn A", 1L, "2026-11-28T02:00:00Z",
				"2026-11-28T03:00:00Z");
		MeetingConflictItemResponse sameNameHigherUserId = item(5L, "An", 1L, "2026-11-28T02:00:00Z",
				"2026-11-28T03:00:00Z");
		MeetingConflictItemResponse sameUserHigherMeetingId = item(2L, "An", 15L, "2026-11-28T02:00:00Z",
				"2026-11-28T03:00:00Z");
		MeetingConflictItemResponse sameUserLowerMeetingId = item(2L, "An", 8L, "2026-11-28T02:00:00Z",
				"2026-11-28T03:00:00Z");

		List<MeetingConflictItemResponse> sorted = List.of(laterStart, longerEnd, vietnameseDStroke,
				sameNameHigherUserId, sameUserHigherMeetingId, vietnameseD, sameUserLowerMeetingId)
			.stream()
			.sorted(MeetingConflictService.conflictItemComparator())
			.toList();

		assertThat(sorted).containsExactly(
				sameUserLowerMeetingId,
				sameUserHigherMeetingId,
				sameNameHigherUserId,
				vietnameseD,
				vietnameseDStroke,
				longerEnd,
				laterStart);
	}

	private static MeetingConflictItemResponse item(Long userId, String fullName, Long meetingId, String startIso,
			String endIso) {
		return new MeetingConflictItemResponse(new MeetingUserSummaryResponse(userId, fullName), meetingId,
				"Họp " + meetingId, Instant.parse(startIso), Instant.parse(endIso));
	}

	private static MeetingRepository.ConfirmedParticipantScheduleRow mockRangeOnlyRow(String startIso, String endIso) {
		MeetingRepository.ConfirmedParticipantScheduleRow row = mock(
				MeetingRepository.ConfirmedParticipantScheduleRow.class);
		given(row.getConfirmedStartTime()).willReturn(Instant.parse(startIso));
		given(row.getConfirmedEndTime()).willReturn(Instant.parse(endIso));
		return row;
	}

	private static MeetingRepository.ConfirmedParticipantScheduleRow mockRow(Long userId, String fullName,
			Long meetingId, String title, String startIso, String endIso) {
		MeetingRepository.ConfirmedParticipantScheduleRow row = mock(
				MeetingRepository.ConfirmedParticipantScheduleRow.class);
		given(row.getUserId()).willReturn(userId);
		given(row.getUserFullName()).willReturn(fullName);
		given(row.getConflictingMeetingId()).willReturn(meetingId);
		given(row.getConflictingMeetingTitle()).willReturn(title);
		given(row.getConfirmedStartTime()).willReturn(Instant.parse(startIso));
		given(row.getConfirmedEndTime()).willReturn(Instant.parse(endIso));
		return row;
	}

	private static MeetingTimeSlot slotWithId(Long id, String startIso, String endIso) {
		MeetingTimeSlot slot = new MeetingTimeSlot(MEETING_ID, Instant.parse(startIso), Instant.parse(endIso));
		ReflectionTestUtils.setField(slot, "id", id);
		return slot;
	}

}
