package com.teamwork.backend.meeting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import com.teamwork.backend.common.access.GroupAccessService;
import com.teamwork.backend.common.access.GroupMembership;
import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.common.page.PageResponse;
import com.teamwork.backend.group.GroupRole;
import com.teamwork.backend.meeting.dto.ConfirmMeetingRequest;
import com.teamwork.backend.meeting.dto.CreateMeetingRequest;
import com.teamwork.backend.meeting.dto.MeetingDetailResponse;
import com.teamwork.backend.meeting.dto.MeetingSummaryResponse;
import com.teamwork.backend.meeting.dto.MeetingUserSummaryResponse;
import com.teamwork.backend.meeting.dto.MeetingVoteParticipantResponse;
import com.teamwork.backend.meeting.dto.MeetingVoteTimeSlotResponse;
import com.teamwork.backend.meeting.dto.MeetingVotesSummaryResponse;
import com.teamwork.backend.meeting.dto.SubmitVotesRequest;
import com.teamwork.backend.meeting.dto.SubmitVotesResponse;
import com.teamwork.backend.meeting.dto.TimeSlotRequest;
import com.teamwork.backend.meeting.port.MeetingConfirmedEvent;
import com.teamwork.backend.meeting.port.MeetingInvitedEvent;
import com.teamwork.backend.meeting.port.MeetingNotificationEventListener;
import com.teamwork.backend.meeting.port.MeetingNotificationPort;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class MeetingServiceTests {

	private static final Long GROUP_ID = 3L;

	private static final Long MEETING_ID = 10L;

	private static final Instant NOW = Instant.parse("2026-11-26T07:00:00Z");

	private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

	@Mock
	private MeetingRepository meetingRepository;

	@Mock
	private MeetingTimeSlotRepository slotRepository;

	@Mock
	private MeetingParticipantRepository participantRepository;

	@Mock
	private MeetingVoteRepository voteRepository;

	@Mock
	private UserRepository userRepository;

	@Mock
	private GroupAccessService groupAccessService;

	@Mock
	private ApplicationEventPublisher eventPublisher;

	private MeetingService meetingService;

	private User user1;

	private User user2;

	private User user3;

	@BeforeEach
	void setUp() {
		this.meetingService = new MeetingService(this.meetingRepository, this.slotRepository,
				this.participantRepository, this.voteRepository, this.userRepository, this.groupAccessService,
				this.eventPublisher, FIXED_CLOCK);
		this.user1 = userWithId(1L, "Nguyễn Văn An");
		this.user2 = userWithId(2L, "Hoàng Văn Dũng");
		this.user3 = userWithId(3L, "Lê Hoàng Đặng");
	}

	@Test
	void nonGroupMemberReceives404() {
		BusinessException notFound = new BusinessException(CommonErrorCode.NOT_FOUND, "Không tìm thấy nhóm");
		given(this.groupAccessService.requireMember(GROUP_ID, 99L)).willThrow(notFound);

		CreateMeetingRequest createRequest = new CreateMeetingRequest("Họp", null, null, null,
				List.of(new TimeSlotRequest(OffsetDateTime.parse("2026-11-28T09:00:00+07:00"),
						OffsetDateTime.parse("2026-11-28T10:00:00+07:00"))));

		assertThatThrownBy(() -> this.meetingService.createMeeting(GROUP_ID, 99L, createRequest))
			.isSameAs(notFound);
		verify(this.meetingRepository, never()).save(any());
	}

	@Test
	void createMeetingNormalizesUtcDeduplicatesParticipantsAddsCreatorAndPublishesEventExcludingCreator() {
		given(this.groupAccessService.requireMember(GROUP_ID, 1L))
			.willReturn(new GroupMembership(GROUP_ID, 1L, GroupRole.MEMBER));
		given(this.groupAccessService.filterMemberIds(GROUP_ID, Set.of(2L, 3L))).willReturn(Set.of(2L, 3L));
		given(this.meetingRepository.save(any(Meeting.class))).willAnswer((inv) -> {
			Meeting m = inv.getArgument(0);
			ReflectionTestUtils.setField(m, "id", MEETING_ID);
			return m;
		});
		AtomicLong slotSeq = new AtomicLong(100L);
		given(this.slotRepository.saveAll(anyList())).willAnswer((inv) -> {
			List<MeetingTimeSlot> list = inv.getArgument(0);
			list.forEach((s) -> ReflectionTestUtils.setField(s, "id", slotSeq.incrementAndGet()));
			return list;
		});
		given(this.userRepository.findAllById(anyCollection())).willReturn(List.of(this.user1, this.user2, this.user3));

		// Hai khung giao nhau một phần vẫn hợp lệ; khung 2 bắt đầu sớm hơn khung 1 phải đứng trước sau khi lưu
		CreateMeetingRequest request = new CreateMeetingRequest("Họp sprint 2", "Nội dung",
				"https://meet.google.com/abc", List.of(2L, 3L, 2L),
				List.of(
						new TimeSlotRequest(OffsetDateTime.parse("2026-11-28T10:00:00+07:00"),
								OffsetDateTime.parse("2026-11-28T12:00:00+07:00")),
						new TimeSlotRequest(OffsetDateTime.parse("2026-11-28T09:30:00+07:00"),
								OffsetDateTime.parse("2026-11-28T11:00:00+07:00"))));

		MeetingDetailResponse response = this.meetingService.createMeeting(GROUP_ID, 1L, request);

		assertThat(response.id()).isEqualTo(MEETING_ID);
		assertThat(response.status()).isEqualTo(MeetingStatus.VOTING);
		assertThat(response.isInvited()).isTrue();
		assertThat(response.totalInvited()).isEqualTo(3);
		assertThat(response.participants()).extracting(MeetingUserSummaryResponse::id).containsExactly(2L, 3L, 1L);
		assertThat(response.timeSlots()).extracting((s) -> s.startTime().toString())
			.containsExactly("2026-11-28T02:30:00Z", "2026-11-28T03:00:00Z");

		ArgumentCaptor<MeetingInvitedEvent> eventCaptor = ArgumentCaptor.forClass(MeetingInvitedEvent.class);
		verify(this.eventPublisher).publishEvent(eventCaptor.capture());
		assertThat(eventCaptor.getValue().creatorFullName()).isEqualTo("Nguyễn Văn An");
		assertThat(eventCaptor.getValue().recipientUserIds()).containsExactlyInAnyOrder(2L, 3L);
		assertThat(eventCaptor.getValue().recipientUserIds()).doesNotContain(1L);
	}

	@Test
	void createMeetingOnlyCreatorDoesNotPublishInviteEvent() {
		given(this.groupAccessService.requireMember(GROUP_ID, 1L))
			.willReturn(new GroupMembership(GROUP_ID, 1L, GroupRole.LEADER));
		given(this.meetingRepository.save(any(Meeting.class))).willAnswer((inv) -> {
			Meeting m = inv.getArgument(0);
			ReflectionTestUtils.setField(m, "id", MEETING_ID);
			return m;
		});
		given(this.slotRepository.saveAll(anyList())).willAnswer((inv) -> {
			List<MeetingTimeSlot> list = inv.getArgument(0);
			ReflectionTestUtils.setField(list.getFirst(), "id", 101L);
			return list;
		});
		given(this.userRepository.findAllById(anyCollection())).willReturn(List.of(this.user1));

		CreateMeetingRequest request = new CreateMeetingRequest("Họp riêng", null, null, null,
				List.of(new TimeSlotRequest(OffsetDateTime.parse("2026-11-28T09:00:00+07:00"),
						OffsetDateTime.parse("2026-11-28T10:00:00+07:00"))));

		MeetingDetailResponse response = this.meetingService.createMeeting(GROUP_ID, 1L, request);

		assertThat(response.totalInvited()).isEqualTo(1);
		verify(this.eventPublisher, never()).publishEvent(any());
	}

	@Test
	void createMeetingRejectsInvalidTimeSlotsAndNonMemberInvitees() {
		given(this.groupAccessService.requireMember(GROUP_ID, 1L))
			.willReturn(new GroupMembership(GROUP_ID, 1L, GroupRole.LEADER));

		CreateMeetingRequest equalEnd = new CreateMeetingRequest("Họp", null, null, null,
				List.of(new TimeSlotRequest(OffsetDateTime.parse("2026-11-28T09:00:00Z"),
						OffsetDateTime.parse("2026-11-28T09:00:00Z"))));
		assertThatThrownBy(() -> this.meetingService.createMeeting(GROUP_ID, 1L, equalEnd))
			.isInstanceOfSatisfying(BusinessException.class,
					(ex) -> assertThat(ex.getErrorCode()).isEqualTo(MeetingErrorCode.INVALID_TIME_SLOT));

		CreateMeetingRequest pastStart = new CreateMeetingRequest("Họp", null, null, null,
				List.of(new TimeSlotRequest(OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC),
						OffsetDateTime.ofInstant(NOW.plusSeconds(3600), ZoneOffset.UTC))));
		assertThatThrownBy(() -> this.meetingService.createMeeting(GROUP_ID, 1L, pastStart))
			.isInstanceOfSatisfying(BusinessException.class,
					(ex) -> assertThat(ex.getErrorCode()).isEqualTo(MeetingErrorCode.INVALID_TIME_SLOT));

		CreateMeetingRequest duplicateAfterUtc = new CreateMeetingRequest("Họp", null, null, null,
				List.of(
						new TimeSlotRequest(OffsetDateTime.parse("2026-11-28T09:00:00+07:00"),
								OffsetDateTime.parse("2026-11-28T10:00:00+07:00")),
						new TimeSlotRequest(OffsetDateTime.parse("2026-11-28T02:00:00Z"),
								OffsetDateTime.parse("2026-11-28T03:00:00Z"))));
		assertThatThrownBy(() -> this.meetingService.createMeeting(GROUP_ID, 1L, duplicateAfterUtc))
			.isInstanceOfSatisfying(BusinessException.class,
					(ex) -> assertThat(ex.getErrorCode()).isEqualTo(MeetingErrorCode.INVALID_TIME_SLOT));

		given(this.groupAccessService.filterMemberIds(GROUP_ID, Set.of(2L, 999L))).willReturn(Set.of(2L));
		CreateMeetingRequest outsiderInvite = new CreateMeetingRequest("Họp", null, null, List.of(2L, 999L),
				List.of(new TimeSlotRequest(OffsetDateTime.parse("2026-11-28T09:00:00+07:00"),
						OffsetDateTime.parse("2026-11-28T10:00:00+07:00"))));
		assertThatThrownBy(() -> this.meetingService.createMeeting(GROUP_ID, 1L, outsiderInvite))
			.isInstanceOfSatisfying(BusinessException.class,
					(ex) -> assertThat(ex.getErrorCode()).isEqualTo(MeetingErrorCode.INVALID_PARTICIPANT));
		verify(this.meetingRepository, never()).save(any());
	}

	@Test
	void notificationListenerSwallowsRuntimeErrorsWithoutPropagating() {
		MeetingNotificationPort port = mock(MeetingNotificationPort.class);
		doThrow(new IllegalStateException("Lỗi thông báo")).when(port).notifyMeetingInvited(any());
		MeetingNotificationEventListener listener = new MeetingNotificationEventListener(port);

		listener.onMeetingInvited(new MeetingInvitedEvent(MEETING_ID, GROUP_ID, "Họp", 1L, "Nguyễn Văn An", Set.of(2L)));

		verify(port).notifyMeetingInvited(any());
	}

	@Test
	void sortsSameNameParticipantsByIdAndSameStartTimeSlotsByEndTime() {
		User sameNameOlder = userWithId(2L, "Lê Hoàng An");
		User sameNameNewer = userWithId(5L, "Lê Hoàng An");
		given(this.groupAccessService.requireMember(GROUP_ID, 5L))
			.willReturn(new GroupMembership(GROUP_ID, 5L, GroupRole.LEADER));
		given(this.groupAccessService.filterMemberIds(GROUP_ID, Set.of(2L))).willReturn(Set.of(2L));
		given(this.meetingRepository.save(any(Meeting.class))).willAnswer((inv) -> {
			Meeting m = inv.getArgument(0);
			ReflectionTestUtils.setField(m, "id", MEETING_ID);
			return m;
		});
		AtomicLong slotSeq = new AtomicLong(100L);
		given(this.slotRepository.saveAll(anyList())).willAnswer((inv) -> {
			List<MeetingTimeSlot> list = inv.getArgument(0);
			list.forEach((s) -> ReflectionTestUtils.setField(s, "id", slotSeq.incrementAndGet()));
			return list;
		});
		given(this.userRepository.findAllById(anyCollection())).willReturn(List.of(sameNameNewer, sameNameOlder));

		CreateMeetingRequest request = new CreateMeetingRequest("Họp tie-breaker", null, null, List.of(2L),
				List.of(
						new TimeSlotRequest(OffsetDateTime.parse("2026-11-28T02:00:00Z"),
								OffsetDateTime.parse("2026-11-28T04:00:00Z")),
						new TimeSlotRequest(OffsetDateTime.parse("2026-11-28T02:00:00Z"),
								OffsetDateTime.parse("2026-11-28T03:00:00Z"))));

		MeetingDetailResponse response = this.meetingService.createMeeting(GROUP_ID, 5L, request);

		assertThat(response.participants()).extracting(MeetingUserSummaryResponse::id).containsExactly(2L, 5L);
		assertThat(response.timeSlots()).extracting((s) -> s.endTime().toString())
			.containsExactly("2026-11-28T03:00:00Z", "2026-11-28T04:00:00Z");
	}

	@Test
	void submitVotesDeduplicatesAndSortsSelectedSlotsByTimeSlotOrder() {
		Meeting meeting = new Meeting(GROUP_ID, 1L, "Họp", null, null, NOW);
		ReflectionTestUtils.setField(meeting, "id", MEETING_ID);
		MeetingTimeSlot slot1 = slotWithId(101L, "2026-11-28T02:00:00Z", "2026-11-28T03:00:00Z");
		MeetingTimeSlot slot2 = slotWithId(102L, "2026-11-28T02:00:00Z", "2026-11-28T04:00:00Z");
		MeetingTimeSlot slot3 = slotWithId(103L, "2026-11-28T07:00:00Z", "2026-11-28T08:00:00Z");

		given(this.groupAccessService.requireMember(GROUP_ID, 2L))
			.willReturn(new GroupMembership(GROUP_ID, 2L, GroupRole.MEMBER));
		given(this.meetingRepository.findByIdAndGroupIdForUpdate(MEETING_ID, GROUP_ID))
			.willReturn(Optional.of(meeting));
		given(this.participantRepository.existsByMeetingIdAndUserId(MEETING_ID, 2L)).willReturn(true);
		given(this.slotRepository.findByMeetingIdOrderByStartTimeAscEndTimeAscIdAsc(MEETING_ID))
			.willReturn(List.of(slot1, slot2, slot3));

		SubmitVotesResponse response = this.meetingService.submitVotes(GROUP_ID, MEETING_ID, 2L,
				new SubmitVotesRequest(List.of(103L, 101L, 103L)));

		assertThat(response.meetingId()).isEqualTo(MEETING_ID);
		assertThat(response.selectedSlotIds()).containsExactly(101L, 103L);
		verify(this.voteRepository).deleteByUserIdAndSlotIdIn(2L, List.of(101L, 102L, 103L));

		@SuppressWarnings("unchecked")
		ArgumentCaptor<List<MeetingVote>> votesCaptor = ArgumentCaptor.forClass(List.class);
		verify(this.voteRepository).saveAll(votesCaptor.capture());
		assertThat(votesCaptor.getValue()).extracting(MeetingVote::getSlotId).containsExactly(101L, 103L);
		assertThat(votesCaptor.getValue()).allSatisfy((vote) -> {
			assertThat(vote.getUserId()).isEqualTo(2L);
			assertThat(vote.getCreatedAt()).isEqualTo(NOW);
		});
	}

	@Test
	void submitVotesWithEmptyListClearsExistingVotesWithoutSaving() {
		Meeting meeting = new Meeting(GROUP_ID, 1L, "Họp", null, null, NOW);
		ReflectionTestUtils.setField(meeting, "id", MEETING_ID);
		MeetingTimeSlot slot1 = slotWithId(101L, "2026-11-28T02:00:00Z", "2026-11-28T03:00:00Z");

		given(this.groupAccessService.requireMember(GROUP_ID, 2L))
			.willReturn(new GroupMembership(GROUP_ID, 2L, GroupRole.MEMBER));
		given(this.meetingRepository.findByIdAndGroupIdForUpdate(MEETING_ID, GROUP_ID))
			.willReturn(Optional.of(meeting));
		given(this.participantRepository.existsByMeetingIdAndUserId(MEETING_ID, 2L)).willReturn(true);
		given(this.slotRepository.findByMeetingIdOrderByStartTimeAscEndTimeAscIdAsc(MEETING_ID))
			.willReturn(List.of(slot1));

		SubmitVotesResponse response = this.meetingService.submitVotes(GROUP_ID, MEETING_ID, 2L,
				new SubmitVotesRequest(List.of()));

		assertThat(response.selectedSlotIds()).isEmpty();
		verify(this.voteRepository).deleteByUserIdAndSlotIdIn(2L, List.of(101L));
		verify(this.voteRepository, never()).saveAll(anyList());
	}

	@Test
	void submitVotesEnforcesErrorOrderAndRejectsInvalidStates() {
		// 1. Không thuộc nhóm -> 404 trước khi chạm MeetingRepository
		BusinessException notFoundGroup = new BusinessException(CommonErrorCode.NOT_FOUND, "Không tìm thấy nhóm");
		given(this.groupAccessService.requireMember(GROUP_ID, 99L)).willThrow(notFoundGroup);
		assertThatThrownBy(() -> this.meetingService.submitVotes(GROUP_ID, MEETING_ID, 99L,
				new SubmitVotesRequest(List.of(101L))))
			.isSameAs(notFoundGroup);
		verify(this.meetingRepository, never()).findByIdAndGroupIdForUpdate(any(), any());

		// 2. Cuộc họp không tồn tại hoặc thuộc nhóm khác -> 404
		given(this.groupAccessService.requireMember(GROUP_ID, 2L))
			.willReturn(new GroupMembership(GROUP_ID, 2L, GroupRole.MEMBER));
		given(this.meetingRepository.findByIdAndGroupIdForUpdate(MEETING_ID, GROUP_ID)).willReturn(Optional.empty());
		assertThatThrownBy(() -> this.meetingService.submitVotes(GROUP_ID, MEETING_ID, 2L,
				new SubmitVotesRequest(List.of(101L))))
			.isInstanceOfSatisfying(BusinessException.class,
					(ex) -> assertThat(ex.getErrorCode()).isEqualTo(CommonErrorCode.NOT_FOUND));

		// 3. Không được mời (kể cả khi cuộc họp đã CONFIRMED) -> 403 FORBIDDEN trước 409
		Meeting confirmedMeeting = new Meeting(GROUP_ID, 1L, "Họp đã chốt", null, null, NOW);
		ReflectionTestUtils.setField(confirmedMeeting, "id", MEETING_ID);
		ReflectionTestUtils.setField(confirmedMeeting, "status", MeetingStatus.CONFIRMED);
		given(this.meetingRepository.findByIdAndGroupIdForUpdate(MEETING_ID, GROUP_ID))
			.willReturn(Optional.of(confirmedMeeting));
		given(this.participantRepository.existsByMeetingIdAndUserId(MEETING_ID, 3L)).willReturn(false);
		given(this.groupAccessService.requireMember(GROUP_ID, 3L))
			.willReturn(new GroupMembership(GROUP_ID, 3L, GroupRole.MEMBER));
		assertThatThrownBy(() -> this.meetingService.submitVotes(GROUP_ID, MEETING_ID, 3L,
				new SubmitVotesRequest(List.of(101L))))
			.isInstanceOfSatisfying(BusinessException.class,
					(ex) -> assertThat(ex.getErrorCode()).isEqualTo(CommonErrorCode.FORBIDDEN));

		// 4. Được mời nhưng cuộc họp đã CONFIRMED -> 409 MEETING_ALREADY_CONFIRMED (trước 400 INVALID_SLOT_SELECTION)
		given(this.participantRepository.existsByMeetingIdAndUserId(MEETING_ID, 2L)).willReturn(true);
		assertThatThrownBy(() -> this.meetingService.submitVotes(GROUP_ID, MEETING_ID, 2L,
				new SubmitVotesRequest(List.of(999L))))
			.isInstanceOfSatisfying(BusinessException.class,
					(ex) -> assertThat(ex.getErrorCode()).isEqualTo(MeetingErrorCode.MEETING_ALREADY_CONFIRMED));

		// 5. Đang VOTING nhưng chọn slot không thuộc cuộc họp -> 400 INVALID_SLOT_SELECTION, không xóa phiếu cũ
		Meeting votingMeeting = new Meeting(GROUP_ID, 1L, "Họp đang bình chọn", null, null, NOW);
		ReflectionTestUtils.setField(votingMeeting, "id", MEETING_ID);
		MeetingTimeSlot slot1 = slotWithId(101L, "2026-11-28T02:00:00Z", "2026-11-28T03:00:00Z");
		given(this.meetingRepository.findByIdAndGroupIdForUpdate(MEETING_ID, GROUP_ID))
			.willReturn(Optional.of(votingMeeting));
		given(this.slotRepository.findByMeetingIdOrderByStartTimeAscEndTimeAscIdAsc(MEETING_ID))
			.willReturn(List.of(slot1));
		assertThatThrownBy(() -> this.meetingService.submitVotes(GROUP_ID, MEETING_ID, 2L,
				new SubmitVotesRequest(List.of(101L, 999L))))
			.isInstanceOfSatisfying(BusinessException.class,
					(ex) -> assertThat(ex.getErrorCode()).isEqualTo(MeetingErrorCode.INVALID_SLOT_SELECTION));
		verify(this.voteRepository, never()).deleteByUserIdAndSlotIdIn(any(), any());
		verify(this.voteRepository, never()).saveAll(anyList());
	}

	@Test
	void getVoteSummaryRejectsNonMemberAndMissingMeeting() {
		BusinessException notFoundGroup = new BusinessException(CommonErrorCode.NOT_FOUND, "Không tìm thấy nhóm");
		given(this.groupAccessService.requireMember(GROUP_ID, 99L)).willThrow(notFoundGroup);
		assertThatThrownBy(() -> this.meetingService.getVoteSummary(GROUP_ID, MEETING_ID, 99L))
			.isSameAs(notFoundGroup);
		verify(this.meetingRepository, never()).findByIdAndGroupId(any(), any());

		given(this.groupAccessService.requireMember(GROUP_ID, 2L))
			.willReturn(new GroupMembership(GROUP_ID, 2L, GroupRole.MEMBER));
		given(this.meetingRepository.findByIdAndGroupId(MEETING_ID, GROUP_ID)).willReturn(Optional.empty());
		assertThatThrownBy(() -> this.meetingService.getVoteSummary(GROUP_ID, MEETING_ID, 2L))
			.isInstanceOfSatisfying(BusinessException.class,
					(ex) -> assertThat(ex.getErrorCode()).isEqualTo(CommonErrorCode.NOT_FOUND));
	}

	@Test
	void getVoteSummaryFiltersRemovedMembersHandlesTiesAndNeverSavesMeeting() {
		Meeting meeting = new Meeting(GROUP_ID, 1L, "Họp", null, null, NOW);
		ReflectionTestUtils.setField(meeting, "id", MEETING_ID);
		MeetingTimeSlot slot1 = slotWithId(101L, "2026-11-28T02:00:00Z", "2026-11-28T03:00:00Z");
		MeetingTimeSlot slot2 = slotWithId(102L, "2026-11-28T04:00:00Z", "2026-11-28T05:00:00Z");
		MeetingTimeSlot slot3 = slotWithId(103L, "2026-11-28T07:00:00Z", "2026-11-28T08:00:00Z");

		given(this.groupAccessService.requireMember(GROUP_ID, 2L))
			.willReturn(new GroupMembership(GROUP_ID, 2L, GroupRole.MEMBER));
		given(this.meetingRepository.findByIdAndGroupId(MEETING_ID, GROUP_ID)).willReturn(Optional.of(meeting));
		given(this.slotRepository.findByMeetingIdOrderByStartTimeAscEndTimeAscIdAsc(MEETING_ID))
			.willReturn(List.of(slot1, slot2, slot3));
		given(this.participantRepository.findByMeetingId(MEETING_ID)).willReturn(List.of(
				new MeetingParticipant(MEETING_ID, 1L),
				new MeetingParticipant(MEETING_ID, 2L),
				new MeetingParticipant(MEETING_ID, 3L),
				new MeetingParticipant(MEETING_ID, 4L)));
		given(this.voteRepository.findBySlotIdIn(List.of(101L, 102L, 103L))).willReturn(List.of(
				new MeetingVote(101L, 1L, NOW),
				new MeetingVote(101L, 2L, NOW),
				new MeetingVote(102L, 2L, NOW),
				new MeetingVote(102L, 3L, NOW),
				new MeetingVote(103L, 1L, NOW),
				new MeetingVote(103L, 4L, NOW)));
		given(this.groupAccessService.filterMemberIds(GROUP_ID, Set.of(1L, 2L, 3L, 4L))).willReturn(Set.of(1L, 2L, 3L));
		given(this.userRepository.findAllById(anyCollection())).willReturn(List.of(this.user1, this.user2, this.user3));

		MeetingVotesSummaryResponse response = this.meetingService.getVoteSummary(GROUP_ID, MEETING_ID, 2L);

		assertThat(response.meetingId()).isEqualTo(MEETING_ID);
		assertThat(response.status()).isEqualTo(MeetingStatus.VOTING);
		assertThat(response.totalInvited()).isEqualTo(3);
		assertThat(response.totalVoted()).isEqualTo(3);
		assertThat(response.mySelectedSlotIds()).containsExactly(101L, 102L);
		assertThat(response.participants()).extracting(MeetingVoteParticipantResponse::id).containsExactly(2L, 3L, 1L);
		assertThat(response.participants()).extracting(MeetingVoteParticipantResponse::hasVoted)
			.containsExactly(true, true, true);
		assertThat(response.timeSlots()).hasSize(3);

		MeetingVoteTimeSlotResponse firstSlot = response.timeSlots().get(0);
		MeetingVoteTimeSlotResponse secondSlot = response.timeSlots().get(1);
		MeetingVoteTimeSlotResponse thirdSlot = response.timeSlots().get(2);
		assertThat(firstSlot.voteCount()).isEqualTo(2);
		assertThat(firstSlot.isSuggested()).isTrue();
		assertThat(firstSlot.voters()).extracting(MeetingUserSummaryResponse::id).containsExactly(2L, 1L);
		assertThat(secondSlot.voteCount()).isEqualTo(2);
		assertThat(secondSlot.isSuggested()).isTrue();
		assertThat(secondSlot.voters()).extracting(MeetingUserSummaryResponse::id).containsExactly(2L, 3L);
		assertThat(thirdSlot.voteCount()).isEqualTo(1);
		assertThat(thirdSlot.isSuggested()).isFalse();
		assertThat(thirdSlot.voters()).extracting(MeetingUserSummaryResponse::id).containsExactly(1L);

		@SuppressWarnings("unchecked")
		ArgumentCaptor<Set<Long>> loadedUserIdsCaptor = ArgumentCaptor.forClass(Set.class);
		verify(this.userRepository).findAllById(loadedUserIdsCaptor.capture());
		assertThat(loadedUserIdsCaptor.getValue()).containsExactlyInAnyOrder(1L, 2L, 3L);
		verify(this.meetingRepository, never()).save(any());
	}

	@Test
	void getVoteSummaryHandlesZeroVotesAndEmptySlots() {
		Meeting meeting = new Meeting(GROUP_ID, 1L, "Họp", null, null, NOW);
		ReflectionTestUtils.setField(meeting, "id", MEETING_ID);
		MeetingTimeSlot slot1 = slotWithId(101L, "2026-11-28T02:00:00Z", "2026-11-28T03:00:00Z");

		given(this.groupAccessService.requireMember(GROUP_ID, 1L))
			.willReturn(new GroupMembership(GROUP_ID, 1L, GroupRole.LEADER));
		given(this.meetingRepository.findByIdAndGroupId(MEETING_ID, GROUP_ID)).willReturn(Optional.of(meeting));
		given(this.slotRepository.findByMeetingIdOrderByStartTimeAscEndTimeAscIdAsc(MEETING_ID))
			.willReturn(List.of(slot1));
		given(this.participantRepository.findByMeetingId(MEETING_ID))
			.willReturn(List.of(new MeetingParticipant(MEETING_ID, 1L)));
		given(this.voteRepository.findBySlotIdIn(List.of(101L))).willReturn(List.of());
		given(this.groupAccessService.filterMemberIds(GROUP_ID, Set.of(1L))).willReturn(Set.of(1L));
		given(this.userRepository.findAllById(anyCollection())).willReturn(List.of(this.user1));

		MeetingVotesSummaryResponse zeroVoteResponse = this.meetingService.getVoteSummary(GROUP_ID, MEETING_ID, 1L);
		assertThat(zeroVoteResponse.totalInvited()).isEqualTo(1);
		assertThat(zeroVoteResponse.totalVoted()).isZero();
		assertThat(zeroVoteResponse.mySelectedSlotIds()).isEmpty();
		assertThat(zeroVoteResponse.timeSlots()).singleElement().satisfies((slot) -> {
			assertThat(slot.voteCount()).isZero();
			assertThat(slot.voters()).isEmpty();
			assertThat(slot.isSuggested()).isFalse();
		});

		// Trường hợp không có khung giờ và không có participant (dữ liệu tối thiểu)
		given(this.slotRepository.findByMeetingIdOrderByStartTimeAscEndTimeAscIdAsc(MEETING_ID)).willReturn(List.of());
		given(this.participantRepository.findByMeetingId(MEETING_ID)).willReturn(List.of());

		MeetingVotesSummaryResponse emptyResponse = this.meetingService.getVoteSummary(GROUP_ID, MEETING_ID, 1L);
		assertThat(emptyResponse.totalInvited()).isZero();
		assertThat(emptyResponse.totalVoted()).isZero();
		assertThat(emptyResponse.participants()).isEmpty();
		assertThat(emptyResponse.timeSlots()).isEmpty();
		verify(this.voteRepository).findBySlotIdIn(List.of(101L));
		verify(this.groupAccessService).filterMemberIds(GROUP_ID, Set.of(1L));
		verify(this.meetingRepository, never()).save(any());
	}

	@Test
	void confirmMeetingEnforcesErrorOrderAndRejectsInvalidStates() {
		// 1. Không thuộc nhóm -> 404 trước khi chạm MeetingRepository
		BusinessException notFoundGroup = new BusinessException(CommonErrorCode.NOT_FOUND, "Không tìm thấy nhóm");
		given(this.groupAccessService.requireMember(GROUP_ID, 99L)).willThrow(notFoundGroup);
		assertThatThrownBy(() -> this.meetingService.confirmMeeting(GROUP_ID, MEETING_ID, 99L,
				new ConfirmMeetingRequest(101L, null)))
			.isSameAs(notFoundGroup);
		verify(this.meetingRepository, never()).findByIdAndGroupIdForUpdate(any(), any());

		// 2. Cuộc họp không tồn tại hoặc thuộc nhóm khác -> 404
		given(this.groupAccessService.requireMember(GROUP_ID, 1L))
			.willReturn(new GroupMembership(GROUP_ID, 1L, GroupRole.LEADER));
		given(this.meetingRepository.findByIdAndGroupIdForUpdate(MEETING_ID, GROUP_ID)).willReturn(Optional.empty());
		assertThatThrownBy(() -> this.meetingService.confirmMeeting(GROUP_ID, MEETING_ID, 1L,
				new ConfirmMeetingRequest(101L, null)))
			.isInstanceOfSatisfying(BusinessException.class,
					(ex) -> assertThat(ex.getErrorCode()).isEqualTo(CommonErrorCode.NOT_FOUND));

		// 3. Thành viên thường không phải creator (kể cả khi cuộc họp đã CONFIRMED) -> 403 FORBIDDEN trước 409
		Meeting confirmedMeeting = new Meeting(GROUP_ID, 1L, "Họp đã chốt", null, "https://meet.google.com/old", NOW);
		ReflectionTestUtils.setField(confirmedMeeting, "id", MEETING_ID);
		ReflectionTestUtils.setField(confirmedMeeting, "status", MeetingStatus.CONFIRMED);
		ReflectionTestUtils.setField(confirmedMeeting, "confirmedSlotId", 101L);
		given(this.meetingRepository.findByIdAndGroupIdForUpdate(MEETING_ID, GROUP_ID))
			.willReturn(Optional.of(confirmedMeeting));
		given(this.groupAccessService.requireMember(GROUP_ID, 2L))
			.willReturn(new GroupMembership(GROUP_ID, 2L, GroupRole.MEMBER));
		assertThatThrownBy(() -> this.meetingService.confirmMeeting(GROUP_ID, MEETING_ID, 2L,
				new ConfirmMeetingRequest(999L, null)))
			.isInstanceOfSatisfying(BusinessException.class,
					(ex) -> assertThat(ex.getErrorCode()).isEqualTo(CommonErrorCode.FORBIDDEN));

		// 4. Creator gọi khi đã CONFIRMED -> 409 MEETING_ALREADY_CONFIRMED trước 400 INVALID_SLOT_SELECTION
		assertThatThrownBy(() -> this.meetingService.confirmMeeting(GROUP_ID, MEETING_ID, 1L,
				new ConfirmMeetingRequest(999L, null)))
			.isInstanceOfSatisfying(BusinessException.class,
					(ex) -> assertThat(ex.getErrorCode()).isEqualTo(MeetingErrorCode.MEETING_ALREADY_CONFIRMED));

		// 5. Đang VOTING nhưng confirmedSlotId không thuộc cuộc họp -> 400 INVALID_SLOT_SELECTION
		Meeting votingMeeting = new Meeting(GROUP_ID, 1L, "Họp", null, null, NOW);
		ReflectionTestUtils.setField(votingMeeting, "id", MEETING_ID);
		MeetingTimeSlot endedAtNow = slotWithId(101L, "2026-11-26T06:00:00Z", "2026-11-26T07:00:00Z");
		MeetingTimeSlot endedBeforeNow = slotWithId(102L, "2026-11-26T05:00:00Z", "2026-11-26T06:59:59Z");
		given(this.meetingRepository.findByIdAndGroupIdForUpdate(MEETING_ID, GROUP_ID))
			.willReturn(Optional.of(votingMeeting));
		given(this.slotRepository.findByMeetingIdOrderByStartTimeAscEndTimeAscIdAsc(MEETING_ID))
			.willReturn(List.of(endedBeforeNow, endedAtNow));
		assertThatThrownBy(() -> this.meetingService.confirmMeeting(GROUP_ID, MEETING_ID, 1L,
				new ConfirmMeetingRequest(999L, null)))
			.isInstanceOfSatisfying(BusinessException.class,
					(ex) -> assertThat(ex.getErrorCode()).isEqualTo(MeetingErrorCode.INVALID_SLOT_SELECTION));

		// 6. Khung giờ đã kết thúc (endTime <= NOW) -> 400 INVALID_TIME_SLOT
		for (Long expiredSlotId : List.of(101L, 102L)) {
			assertThatThrownBy(() -> this.meetingService.confirmMeeting(GROUP_ID, MEETING_ID, 1L,
					new ConfirmMeetingRequest(expiredSlotId, null)))
				.isInstanceOfSatisfying(BusinessException.class,
						(ex) -> assertThat(ex.getErrorCode()).isEqualTo(MeetingErrorCode.INVALID_TIME_SLOT));
		}
		verify(this.meetingRepository, never()).save(any());
		verify(this.eventPublisher, never()).publishEvent(any());
	}

	@Test
	void confirmMeetingByUninvitedLeaderWhenCreatorLeftLoadsCreatorFiltersRecipientsAndPopulatesTimes() {
		Meeting meeting = new Meeting(GROUP_ID, 1L, "Họp sprint", "Mô tả", "https://meet.google.com/old", NOW);
		ReflectionTestUtils.setField(meeting, "id", MEETING_ID);
		MeetingTimeSlot slot1 = slotWithId(101L, "2026-11-28T02:00:00Z", "2026-11-28T03:00:00Z");
		MeetingTimeSlot slot2 = slotWithId(102L, "2026-11-28T07:00:00Z", "2026-11-28T08:00:00Z");

		// Creator (1L) đã rời nhóm; LEADER (3L) không nằm trong meeting_participants
		given(this.groupAccessService.requireMember(GROUP_ID, 3L))
			.willReturn(new GroupMembership(GROUP_ID, 3L, GroupRole.LEADER));
		given(this.meetingRepository.findByIdAndGroupIdForUpdate(MEETING_ID, GROUP_ID))
			.willReturn(Optional.of(meeting));
		given(this.slotRepository.findByMeetingIdOrderByStartTimeAscEndTimeAscIdAsc(MEETING_ID))
			.willReturn(List.of(slot1, slot2));
		given(this.participantRepository.findByMeetingId(MEETING_ID))
			.willReturn(List.of(new MeetingParticipant(MEETING_ID, 1L), new MeetingParticipant(MEETING_ID, 2L)));
		given(this.groupAccessService.filterMemberIds(GROUP_ID, Set.of(1L, 2L))).willReturn(Set.of(2L));
		given(this.userRepository.findAllById(anyCollection())).willReturn(List.of(this.user1, this.user2, this.user3));

		MeetingDetailResponse response = this.meetingService.confirmMeeting(GROUP_ID, MEETING_ID, 3L,
				new ConfirmMeetingRequest(102L, null));

		assertThat(response.status()).isEqualTo(MeetingStatus.CONFIRMED);
		assertThat(response.confirmedSlotId()).isEqualTo(102L);
		assertThat(response.confirmedStartTime()).isEqualTo(Instant.parse("2026-11-28T07:00:00Z"));
		assertThat(response.confirmedEndTime()).isEqualTo(Instant.parse("2026-11-28T08:00:00Z"));
		assertThat(response.externalLink()).isEqualTo("https://meet.google.com/old");
		assertThat(response.creator()).isEqualTo(new MeetingUserSummaryResponse(1L, "Nguyễn Văn An"));
		assertThat(response.isInvited()).isFalse();
		assertThat(response.totalInvited()).isEqualTo(1);
		assertThat(response.participants()).containsExactly(new MeetingUserSummaryResponse(2L, "Hoàng Văn Dũng"));

		@SuppressWarnings("unchecked")
		ArgumentCaptor<Set<Long>> loadedUsersCaptor = ArgumentCaptor.forClass(Set.class);
		verify(this.userRepository).findAllById(loadedUsersCaptor.capture());
		assertThat(loadedUsersCaptor.getValue()).containsExactlyInAnyOrder(1L, 2L, 3L);

		ArgumentCaptor<MeetingConfirmedEvent> eventCaptor = ArgumentCaptor.forClass(MeetingConfirmedEvent.class);
		verify(this.eventPublisher).publishEvent(eventCaptor.capture());
		assertThat(eventCaptor.getValue().confirmedByUserId()).isEqualTo(3L);
		assertThat(eventCaptor.getValue().confirmedByFullName()).isEqualTo("Lê Hoàng Đặng");
		assertThat(eventCaptor.getValue().confirmedSlotId()).isEqualTo(102L);
		assertThat(eventCaptor.getValue().recipientUserIds()).containsExactly(2L);
	}

	@Test
	void confirmMeetingClearsOrUpdatesExternalLinkAndSkipsEventWhenOnlyActorActive() {
		Meeting meetingToClear = new Meeting(GROUP_ID, 1L, "Họp", null, "https://meet.google.com/old", NOW);
		ReflectionTestUtils.setField(meetingToClear, "id", MEETING_ID);
		MeetingTimeSlot slot1 = slotWithId(101L, "2026-11-28T02:00:00Z", "2026-11-28T03:00:00Z");

		given(this.groupAccessService.requireMember(GROUP_ID, 1L))
			.willReturn(new GroupMembership(GROUP_ID, 1L, GroupRole.LEADER));
		given(this.meetingRepository.findByIdAndGroupIdForUpdate(MEETING_ID, GROUP_ID))
			.willReturn(Optional.of(meetingToClear));
		given(this.slotRepository.findByMeetingIdOrderByStartTimeAscEndTimeAscIdAsc(MEETING_ID))
			.willReturn(List.of(slot1));
		given(this.participantRepository.findByMeetingId(MEETING_ID))
			.willReturn(List.of(new MeetingParticipant(MEETING_ID, 1L)));
		given(this.groupAccessService.filterMemberIds(GROUP_ID, Set.of(1L))).willReturn(Set.of(1L));
		given(this.userRepository.findAllById(anyCollection())).willReturn(List.of(this.user1));

		MeetingDetailResponse cleared = this.meetingService.confirmMeeting(GROUP_ID, MEETING_ID, 1L,
				new ConfirmMeetingRequest(101L, "   "));
		assertThat(cleared.externalLink()).isNull();
		verify(this.eventPublisher, never()).publishEvent(any());

		Meeting meetingToOverwrite = new Meeting(GROUP_ID, 1L, "Họp 2", null, "https://meet.google.com/old", NOW);
		ReflectionTestUtils.setField(meetingToOverwrite, "id", MEETING_ID);
		given(this.meetingRepository.findByIdAndGroupIdForUpdate(MEETING_ID, GROUP_ID))
			.willReturn(Optional.of(meetingToOverwrite));
		MeetingDetailResponse overwritten = this.meetingService.confirmMeeting(GROUP_ID, MEETING_ID, 1L,
				new ConfirmMeetingRequest(101L, "  https://meet.google.com/new  "));
		assertThat(overwritten.externalLink()).isEqualTo("https://meet.google.com/new");
	}

	@Test
	void notificationListenerSwallowsRuntimeErrorsOnConfirmedEvent() {
		MeetingNotificationPort port = mock(MeetingNotificationPort.class);
		doThrow(new IllegalStateException("Lỗi thông báo")).when(port).notifyMeetingConfirmed(any());
		MeetingNotificationEventListener listener = new MeetingNotificationEventListener(port);

		listener.onMeetingConfirmed(new MeetingConfirmedEvent(MEETING_ID, GROUP_ID, "Họp", 101L,
				Instant.parse("2026-11-28T02:00:00Z"), Instant.parse("2026-11-28T03:00:00Z"), 1L, "Nguyễn Văn An",
				Set.of(2L)));

		verify(port).notifyMeetingConfirmed(any());
	}

	@Test
	void listMeetingsRejectsNonMemberAndSkipsBatchQueriesWhenPageEmpty() {
		BusinessException notFoundGroup = new BusinessException(CommonErrorCode.NOT_FOUND, "Không tìm thấy nhóm");
		given(this.groupAccessService.requireMember(GROUP_ID, 99L)).willThrow(notFoundGroup);

		assertThatThrownBy(() -> this.meetingService.listMeetings(GROUP_ID, 99L, null, 0, 20))
			.isSameAs(notFoundGroup);
		verify(this.meetingRepository, never()).countByGroupAndFilter(any(), any(), any());

		given(this.groupAccessService.requireMember(GROUP_ID, 1L))
			.willReturn(new GroupMembership(GROUP_ID, 1L, GroupRole.LEADER));
		given(this.meetingRepository.countByGroupAndFilter(GROUP_ID, "DEFAULT", NOW)).willReturn(5L);

		PageResponse<MeetingSummaryResponse> outOfRange = this.meetingService.listMeetings(GROUP_ID, 1L, null,
				Integer.MAX_VALUE, 100);
		assertThat(outOfRange.items()).isEmpty();
		assertThat(outOfRange.page()).isEqualTo(Integer.MAX_VALUE);
		assertThat(outOfRange.size()).isEqualTo(100);
		assertThat(outOfRange.totalItems()).isEqualTo(5L);
		assertThat(outOfRange.totalPages()).isEqualTo(1);
		verify(this.meetingRepository, never()).findPageIdsByGroupAndFilter(any(), any(), any(), anyInt(), anyLong());
		verify(this.meetingRepository, never()).findListRowsByIdIn(anyCollection());
	}

	@Test
	void listMeetingsPreservesPageIdOrderAndDefaultsZeroWhenStatsAbsent() {
		given(this.groupAccessService.requireMember(GROUP_ID, 2L))
			.willReturn(new GroupMembership(GROUP_ID, 2L, GroupRole.MEMBER));
		given(this.meetingRepository.countByGroupAndFilter(GROUP_ID, "ALL", NOW)).willReturn(2L);
		given(this.meetingRepository.findPageIdsByGroupAndFilter(GROUP_ID, "ALL", NOW, 20, 0L))
			.willReturn(List.of(12L, 11L));

		MeetingRepository.MeetingListRow row12 = mockListRow(12L, "Họp B", MeetingStatus.CONFIRMED,
				"https://meet.google.com/b", NOW.plusSeconds(3600), NOW.plusSeconds(7200), 1L, "Nguyễn Văn An");
		MeetingRepository.MeetingListRow row11 = mockListRow(11L, "Họp A", MeetingStatus.VOTING, null, null, null, 3L,
				"Lê Hoàng Đặng");
		given(this.meetingRepository.findListRowsByIdIn(List.of(12L, 11L))).willReturn(List.of(row11, row12));

		MeetingParticipantRepository.ParticipantStats pStats12 = mockParticipantStats(12L, 3L, 1L);
		given(this.participantRepository.summarizeActiveParticipants(GROUP_ID, List.of(12L, 11L), 2L))
			.willReturn(List.of(pStats12));
		MeetingVoteRepository.VoteStats vStats12 = mockVoteStats(12L, 2L, 1L);
		given(this.voteRepository.summarizeActiveVotes(GROUP_ID, List.of(12L, 11L), 2L))
			.willReturn(List.of(vStats12));
		MeetingTimeSlotRepository.SlotCount slotCount11 = mockSlotCount(11L, 3L);
		MeetingTimeSlotRepository.SlotCount slotCount12 = mockSlotCount(12L, 2L);
		given(this.slotRepository.countByMeetingIdIn(List.of(12L, 11L)))
			.willReturn(List.of(slotCount11, slotCount12));

		PageResponse<MeetingSummaryResponse> page = this.meetingService.listMeetings(GROUP_ID, 2L,
				MeetingStatusFilter.ALL, 0, 20);

		assertThat(page.totalItems()).isEqualTo(2L);
		assertThat(page.totalPages()).isEqualTo(1);
		assertThat(page.items()).extracting(MeetingSummaryResponse::id).containsExactly(12L, 11L);

		MeetingSummaryResponse first = page.items().get(0);
		assertThat(first.status()).isEqualTo(MeetingStatus.CONFIRMED);
		assertThat(first.totalInvited()).isEqualTo(3);
		assertThat(first.totalVoted()).isEqualTo(2);
		assertThat(first.hasMyVote()).isTrue();
		assertThat(first.isInvited()).isTrue();
		assertThat(first.slotCount()).isEqualTo(2);

		MeetingSummaryResponse second = page.items().get(1);
		assertThat(second.status()).isEqualTo(MeetingStatus.VOTING);
		assertThat(second.totalInvited()).isZero();
		assertThat(second.totalVoted()).isZero();
		assertThat(second.hasMyVote()).isFalse();
		assertThat(second.isInvited()).isFalse();
		assertThat(second.slotCount()).isEqualTo(3);
	}

	@Test
	void getMeetingDetailIncludesConfirmedTimesAndLoadsLeftCreatorWithoutCountingThemInParticipants() {
		BusinessException notFoundGroup = new BusinessException(CommonErrorCode.NOT_FOUND, "Không tìm thấy nhóm");
		given(this.groupAccessService.requireMember(GROUP_ID, 99L)).willThrow(notFoundGroup);
		assertThatThrownBy(() -> this.meetingService.getMeetingDetail(GROUP_ID, MEETING_ID, 99L))
			.isSameAs(notFoundGroup);
		verify(this.meetingRepository, never()).findByIdAndGroupId(any(), any());

		given(this.groupAccessService.requireMember(GROUP_ID, 2L))
			.willReturn(new GroupMembership(GROUP_ID, 2L, GroupRole.MEMBER));
		given(this.meetingRepository.findByIdAndGroupId(MEETING_ID, GROUP_ID)).willReturn(Optional.empty());
		assertThatThrownBy(() -> this.meetingService.getMeetingDetail(GROUP_ID, MEETING_ID, 2L))
			.isInstanceOfSatisfying(BusinessException.class,
					(ex) -> assertThat(ex.getErrorCode()).isEqualTo(CommonErrorCode.NOT_FOUND));

		Meeting confirmedMeeting = new Meeting(GROUP_ID, 1L, "Họp đã chốt", "Ghi chú", "https://meet.google.com/abc",
				NOW);
		ReflectionTestUtils.setField(confirmedMeeting, "id", MEETING_ID);
		ReflectionTestUtils.setField(confirmedMeeting, "status", MeetingStatus.CONFIRMED);
		ReflectionTestUtils.setField(confirmedMeeting, "confirmedSlotId", 102L);
		MeetingTimeSlot slot1 = slotWithId(101L, "2026-11-28T02:00:00Z", "2026-11-28T03:00:00Z");
		MeetingTimeSlot slot2 = slotWithId(102L, "2026-11-28T07:00:00Z", "2026-11-28T08:00:00Z");

		given(this.meetingRepository.findByIdAndGroupId(MEETING_ID, GROUP_ID))
			.willReturn(Optional.of(confirmedMeeting));
		given(this.slotRepository.findByMeetingIdOrderByStartTimeAscEndTimeAscIdAsc(MEETING_ID))
			.willReturn(List.of(slot1, slot2));
		given(this.participantRepository.findByMeetingId(MEETING_ID))
			.willReturn(List.of(new MeetingParticipant(MEETING_ID, 1L), new MeetingParticipant(MEETING_ID, 2L)));
		// Creator (1L) đã rời nhóm
		given(this.groupAccessService.filterMemberIds(GROUP_ID, Set.of(1L, 2L))).willReturn(Set.of(2L));
		given(this.userRepository.findAllById(anyCollection())).willReturn(List.of(this.user1, this.user2));

		MeetingDetailResponse detail = this.meetingService.getMeetingDetail(GROUP_ID, MEETING_ID, 2L);
		assertThat(detail.status()).isEqualTo(MeetingStatus.CONFIRMED);
		assertThat(detail.confirmedSlotId()).isEqualTo(102L);
		assertThat(detail.confirmedStartTime()).isEqualTo(Instant.parse("2026-11-28T07:00:00Z"));
		assertThat(detail.confirmedEndTime()).isEqualTo(Instant.parse("2026-11-28T08:00:00Z"));
		assertThat(detail.creator()).isEqualTo(new MeetingUserSummaryResponse(1L, "Nguyễn Văn An"));
		assertThat(detail.totalInvited()).isEqualTo(1);
		assertThat(detail.isInvited()).isTrue();
		assertThat(detail.participants()).containsExactly(new MeetingUserSummaryResponse(2L, "Hoàng Văn Dũng"));

		@SuppressWarnings("unchecked")
		ArgumentCaptor<Set<Long>> loadedUserIdsCaptor = ArgumentCaptor.forClass(Set.class);
		verify(this.userRepository).findAllById(loadedUserIdsCaptor.capture());
		assertThat(loadedUserIdsCaptor.getValue()).containsExactlyInAnyOrder(1L, 2L);

		Meeting votingMeeting = new Meeting(GROUP_ID, 1L, "Họp đang bình chọn", null, null, NOW);
		ReflectionTestUtils.setField(votingMeeting, "id", MEETING_ID);
		given(this.meetingRepository.findByIdAndGroupId(MEETING_ID, GROUP_ID)).willReturn(Optional.of(votingMeeting));
		MeetingDetailResponse votingDetail = this.meetingService.getMeetingDetail(GROUP_ID, MEETING_ID, 2L);
		assertThat(votingDetail.status()).isEqualTo(MeetingStatus.VOTING);
		assertThat(votingDetail.confirmedSlotId()).isNull();
		assertThat(votingDetail.confirmedStartTime()).isNull();
		assertThat(votingDetail.confirmedEndTime()).isNull();
	}

	private static MeetingRepository.MeetingListRow mockListRow(Long id, String title, MeetingStatus status,
			String externalLink, Instant confirmedStart, Instant confirmedEnd, Long creatorId,
			String creatorFullName) {
		MeetingRepository.MeetingListRow row = mock(MeetingRepository.MeetingListRow.class);
		given(row.getId()).willReturn(id);
		given(row.getGroupId()).willReturn(GROUP_ID);
		given(row.getTitle()).willReturn(title);
		given(row.getDescription()).willReturn(null);
		given(row.getStatus()).willReturn(status);
		given(row.getExternalLink()).willReturn(externalLink);
		given(row.getConfirmedStartTime()).willReturn(confirmedStart);
		given(row.getConfirmedEndTime()).willReturn(confirmedEnd);
		given(row.getCreatorId()).willReturn(creatorId);
		given(row.getCreatorFullName()).willReturn(creatorFullName);
		given(row.getCreatedAt()).willReturn(NOW);
		return row;
	}

	private static MeetingParticipantRepository.ParticipantStats mockParticipantStats(Long meetingId, long totalInvited,
			long currentUserCount) {
		MeetingParticipantRepository.ParticipantStats stats = mock(MeetingParticipantRepository.ParticipantStats.class);
		given(stats.getMeetingId()).willReturn(meetingId);
		given(stats.getTotalInvited()).willReturn(totalInvited);
		given(stats.getCurrentUserCount()).willReturn(currentUserCount);
		return stats;
	}

	private static MeetingVoteRepository.VoteStats mockVoteStats(Long meetingId, long totalVoted,
			long currentUserVoteCount) {
		MeetingVoteRepository.VoteStats stats = mock(MeetingVoteRepository.VoteStats.class);
		given(stats.getMeetingId()).willReturn(meetingId);
		given(stats.getTotalVoted()).willReturn(totalVoted);
		given(stats.getCurrentUserVoteCount()).willReturn(currentUserVoteCount);
		return stats;
	}

	private static MeetingTimeSlotRepository.SlotCount mockSlotCount(Long meetingId, long slotCount) {
		MeetingTimeSlotRepository.SlotCount count = mock(MeetingTimeSlotRepository.SlotCount.class);
		given(count.getMeetingId()).willReturn(meetingId);
		given(count.getSlotCount()).willReturn(slotCount);
		return count;
	}

	private static MeetingTimeSlot slotWithId(Long id, String startIso, String endIso) {
		MeetingTimeSlot slot = new MeetingTimeSlot(MEETING_ID, Instant.parse(startIso), Instant.parse(endIso));
		ReflectionTestUtils.setField(slot, "id", id);
		return slot;
	}

	private static User userWithId(Long id, String fullName) {
		User user = new User(fullName, "user" + id + "@example.com", "$2a$10$hash");
		ReflectionTestUtils.setField(user, "id", id);
		return user;
	}

}
