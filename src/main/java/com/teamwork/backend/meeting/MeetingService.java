package com.teamwork.backend.meeting;

import java.text.Collator;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.teamwork.backend.common.access.GroupAccessService;
import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.meeting.dto.CreateMeetingRequest;
import com.teamwork.backend.meeting.dto.MeetingDetailResponse;
import com.teamwork.backend.meeting.dto.MeetingUserSummaryResponse;
import com.teamwork.backend.meeting.dto.SubmitVotesRequest;
import com.teamwork.backend.meeting.dto.SubmitVotesResponse;
import com.teamwork.backend.meeting.dto.TimeSlotRequest;
import com.teamwork.backend.meeting.dto.TimeSlotResponse;
import com.teamwork.backend.meeting.port.MeetingInvitedEvent;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MeetingService {

	private static final Comparator<MeetingTimeSlot> SLOT_ORDER = Comparator
		.comparing(MeetingTimeSlot::getStartTime)
		.thenComparing(MeetingTimeSlot::getEndTime)
		.thenComparing(MeetingTimeSlot::getId);

	private final MeetingRepository meetingRepository;

	private final MeetingTimeSlotRepository meetingTimeSlotRepository;

	private final MeetingParticipantRepository meetingParticipantRepository;

	private final MeetingVoteRepository meetingVoteRepository;

	private final UserRepository userRepository;

	private final GroupAccessService groupAccessService;

	private final ApplicationEventPublisher eventPublisher;

	private final Clock clock;

	public MeetingService(MeetingRepository meetingRepository, MeetingTimeSlotRepository meetingTimeSlotRepository,
			MeetingParticipantRepository meetingParticipantRepository, MeetingVoteRepository meetingVoteRepository,
			UserRepository userRepository, GroupAccessService groupAccessService,
			ApplicationEventPublisher eventPublisher, Clock clock) {
		this.meetingRepository = meetingRepository;
		this.meetingTimeSlotRepository = meetingTimeSlotRepository;
		this.meetingParticipantRepository = meetingParticipantRepository;
		this.meetingVoteRepository = meetingVoteRepository;
		this.userRepository = userRepository;
		this.groupAccessService = groupAccessService;
		this.eventPublisher = eventPublisher;
		this.clock = clock;
	}

	/**
	 * Tạo cuộc họp và đề xuất các khung giờ dự kiến (UC13, #27). Người tạo tự động có mặt trong danh sách
	 * tham gia và nhận thông tin chi tiết ngay sau khi lưu.
	 */
	@Transactional
	public MeetingDetailResponse createMeeting(Long groupId, Long currentUserId, CreateMeetingRequest request) {
		this.groupAccessService.requireMember(groupId, currentUserId);

		Instant now = Instant.now(this.clock).truncatedTo(ChronoUnit.MICROS);
		List<NormalizedSlot> normalizedSlots = validateAndNormalizeSlots(request.timeSlots(), now);

		Set<Long> invitedIds = (request.invitedUserIds() != null) ? new LinkedHashSet<>(request.invitedUserIds())
				: new LinkedHashSet<>();
		if (!invitedIds.isEmpty()) {
			Set<Long> activeInvitedIds = this.groupAccessService.filterMemberIds(groupId, invitedIds);
			if (!activeInvitedIds.containsAll(invitedIds)) {
				throw new BusinessException(MeetingErrorCode.INVALID_PARTICIPANT);
			}
		}

		Set<Long> participantIds = new LinkedHashSet<>(invitedIds);
		participantIds.add(currentUserId);

		Meeting meeting = this.meetingRepository.save(new Meeting(groupId, currentUserId, request.title(),
				request.description(), request.externalLink(), now));

		List<MeetingTimeSlot> savedSlots = this.meetingTimeSlotRepository.saveAll(normalizedSlots.stream()
			.map((slot) -> new MeetingTimeSlot(meeting.getId(), slot.startTime(), slot.endTime()))
			.toList());
		List<MeetingTimeSlot> orderedSlots = savedSlots.stream().sorted(SLOT_ORDER).toList();

		this.meetingParticipantRepository.saveAll(participantIds.stream()
			.map((userId) -> new MeetingParticipant(meeting.getId(), userId))
			.toList());

		Map<Long, User> usersById = loadUsersById(participantIds);
		MeetingUserSummaryResponse creator = toUserSummary(usersById, currentUserId);

		Set<Long> recipients = participantIds.stream()
			.filter((id) -> !id.equals(currentUserId))
			.collect(Collectors.toUnmodifiableSet());
		if (!recipients.isEmpty()) {
			this.eventPublisher.publishEvent(new MeetingInvitedEvent(meeting.getId(), groupId, meeting.getTitle(),
					creator.id(), creator.fullName(), recipients));
		}

		return buildDetailResponse(meeting, currentUserId, participantIds, orderedSlots, usersById);
	}

	/**
	 * Ghi nhận, cập nhật hoặc hủy bình chọn khung giờ họp của thành viên được mời (UC14, #28).
	 */
	@Transactional
	public SubmitVotesResponse submitVotes(Long groupId, Long meetingId, Long currentUserId,
			SubmitVotesRequest request) {
		this.groupAccessService.requireMember(groupId, currentUserId);

		Meeting meeting = this.meetingRepository.findByIdAndGroupIdForUpdate(meetingId, groupId)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND, "Không tìm thấy cuộc họp"));

		if (!this.meetingParticipantRepository.existsByMeetingIdAndUserId(meetingId, currentUserId)) {
			throw new BusinessException(CommonErrorCode.FORBIDDEN,
					"Bạn không nằm trong danh sách tham gia cuộc họp này");
		}

		if (meeting.getStatus() == MeetingStatus.CONFIRMED) {
			throw new BusinessException(MeetingErrorCode.MEETING_ALREADY_CONFIRMED);
		}

		List<MeetingTimeSlot> meetingSlots = this.meetingTimeSlotRepository
			.findByMeetingIdOrderByStartTimeAscEndTimeAscIdAsc(meetingId);

		Set<Long> uniqueSlotIds = new LinkedHashSet<>(request.selectedSlotIds());
		List<Long> orderedSelectedSlotIds = meetingSlots.stream()
			.map(MeetingTimeSlot::getId)
			.filter(uniqueSlotIds::contains)
			.toList();
		if (orderedSelectedSlotIds.size() != uniqueSlotIds.size()) {
			throw new BusinessException(MeetingErrorCode.INVALID_SLOT_SELECTION);
		}

		List<Long> allSlotIds = meetingSlots.stream().map(MeetingTimeSlot::getId).toList();
		if (!allSlotIds.isEmpty()) {
			this.meetingVoteRepository.deleteByUserIdAndSlotIdIn(currentUserId, allSlotIds);
		}

		if (!orderedSelectedSlotIds.isEmpty()) {
			Instant now = Instant.now(this.clock).truncatedTo(ChronoUnit.MICROS);
			this.meetingVoteRepository.saveAll(orderedSelectedSlotIds.stream()
				.map((slotId) -> new MeetingVote(slotId, currentUserId, now))
				.toList());
		}

		return new SubmitVotesResponse(meetingId, orderedSelectedSlotIds);
	}

	private static List<NormalizedSlot> validateAndNormalizeSlots(List<TimeSlotRequest> slotRequests, Instant now) {
		List<NormalizedSlot> normalizedSlots = new ArrayList<>(slotRequests.size());
		Set<NormalizedSlot> seenSlots = new HashSet<>();
		for (TimeSlotRequest slotRequest : slotRequests) {
			Instant start = slotRequest.startTime().toInstant().truncatedTo(ChronoUnit.MICROS);
			Instant end = slotRequest.endTime().toInstant().truncatedTo(ChronoUnit.MICROS);
			if (!start.isBefore(end)) {
				throw new BusinessException(MeetingErrorCode.INVALID_TIME_SLOT,
						"Thời gian kết thúc phải sau thời gian bắt đầu");
			}
			if (!start.isAfter(now)) {
				throw new BusinessException(MeetingErrorCode.INVALID_TIME_SLOT,
						"Thời gian bắt đầu phải nằm trong tương lai");
			}
			NormalizedSlot candidate = new NormalizedSlot(start, end);
			if (!seenSlots.add(candidate)) {
				throw new BusinessException(MeetingErrorCode.INVALID_TIME_SLOT,
						"Các khung giờ đề xuất không được trùng nhau");
			}
			normalizedSlots.add(candidate);
		}
		return normalizedSlots;
	}

	private Map<Long, User> loadUsersById(Collection<Long> userIds) {
		if (userIds.isEmpty()) {
			return Map.of();
		}
		return this.userRepository.findAllById(userIds)
			.stream()
			.collect(Collectors.toMap(User::getId, Function.identity()));
	}

	private static MeetingDetailResponse buildDetailResponse(Meeting meeting, Long currentUserId,
			Set<Long> activeParticipantIds, List<MeetingTimeSlot> orderedSlots, Map<Long, User> usersById) {
		List<MeetingUserSummaryResponse> participants = activeParticipantIds.stream()
			.map((userId) -> toUserSummary(usersById, userId))
			.sorted(vietnameseUserComparator())
			.toList();
		List<TimeSlotResponse> timeSlots = orderedSlots.stream().map(TimeSlotResponse::from).toList();
		return new MeetingDetailResponse(meeting.getId(), meeting.getGroupId(), meeting.getTitle(),
				meeting.getDescription(), meeting.getExternalLink(), meeting.getStatus(), meeting.getConfirmedSlotId(),
				null, null, toUserSummary(usersById, meeting.getCreatorId()),
				activeParticipantIds.contains(currentUserId), activeParticipantIds.size(), participants, timeSlots,
				meeting.getCreatedAt(), meeting.getUpdatedAt());
	}

	private static MeetingUserSummaryResponse toUserSummary(Map<Long, User> usersById, Long userId) {
		User user = usersById.get(userId);
		if (user == null) {
			throw new IllegalStateException("Không tìm thấy thông tin người dùng " + userId);
		}
		return new MeetingUserSummaryResponse(user.getId(), user.getFullName());
	}

	static Comparator<MeetingUserSummaryResponse> vietnameseUserComparator() {
		Collator collator = Collator.getInstance(Locale.of("vi", "VN"));
		collator.setStrength(Collator.TERTIARY);
		return Comparator
			.comparing(MeetingUserSummaryResponse::fullName, (first, second) -> {
				int cmp = collator.compare(first, second);
				return (cmp != 0) ? cmp : first.compareTo(second);
			})
			.thenComparing(MeetingUserSummaryResponse::id);
	}

	private record NormalizedSlot(Instant startTime, Instant endTime) {

	}

}
