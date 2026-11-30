package com.teamwork.backend.meeting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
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
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import com.teamwork.backend.common.access.GroupAccessService;
import com.teamwork.backend.common.access.GroupMembership;
import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.group.GroupRole;
import com.teamwork.backend.meeting.dto.CreateMeetingRequest;
import com.teamwork.backend.meeting.dto.MeetingDetailResponse;
import com.teamwork.backend.meeting.dto.MeetingUserSummaryResponse;
import com.teamwork.backend.meeting.dto.TimeSlotRequest;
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
				this.participantRepository, this.userRepository, this.groupAccessService, this.eventPublisher,
				FIXED_CLOCK);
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

	private static User userWithId(Long id, String fullName) {
		User user = new User(fullName, "user" + id + "@example.com", "$2a$10$hash");
		ReflectionTestUtils.setField(user, "id", id);
		return user;
	}

}
