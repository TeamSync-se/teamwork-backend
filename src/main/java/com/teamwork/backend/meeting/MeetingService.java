package com.teamwork.backend.meeting;

import java.text.Collator;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.teamwork.backend.common.access.GroupAccessService;
import com.teamwork.backend.common.access.GroupMembership;
import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.common.page.PageResponse;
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
import com.teamwork.backend.meeting.dto.TimeSlotResponse;
import com.teamwork.backend.meeting.port.MeetingConfirmedEvent;
import com.teamwork.backend.meeting.port.MeetingInvitedEvent;
import com.teamwork.backend.user.User;
import com.teamwork.backend.user.UserRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MeetingService {

	private static final String DEFAULT_STATUS_FILTER = "DEFAULT";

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
	 * Xem danh sách cuộc họp của nhóm có phân trang, hỗ trợ lọc theo trạng thái/thời điểm và sắp xếp 2 nhóm ổn
	 * định (UC15, FR-22, #31).
	 */
	@Transactional(readOnly = true)
	public PageResponse<MeetingSummaryResponse> listMeetings(Long groupId, Long currentUserId,
			MeetingStatusFilter statusFilter, int page, int size) {
		this.groupAccessService.requireMember(groupId, currentUserId);

		Instant now = Instant.now(this.clock).truncatedTo(ChronoUnit.MICROS);
		String filter = (statusFilter == null) ? DEFAULT_STATUS_FILTER : statusFilter.name();
		long totalItems = this.meetingRepository.countByGroupAndFilter(groupId, filter, now);
		int totalPages = (totalItems == 0) ? 0 : Math.toIntExact(Math.ceilDiv(totalItems, size));
		long offset = (long) page * size;
		if (totalItems == 0 || offset >= totalItems) {
			return new PageResponse<>(List.of(), page, size, totalItems, totalPages);
		}

		List<Long> pageIds = this.meetingRepository.findPageIdsByGroupAndFilter(groupId, filter, now, size, offset);
		if (pageIds.isEmpty()) {
			return new PageResponse<>(List.of(), page, size, totalItems, totalPages);
		}

		Map<Long, MeetingRepository.MeetingListRow> rowsById = this.meetingRepository.findListRowsByIdIn(pageIds)
			.stream()
			.collect(Collectors.toMap(MeetingRepository.MeetingListRow::getId, Function.identity()));
		Map<Long, MeetingParticipantRepository.ParticipantStats> participantStatsByMeetingId = this.meetingParticipantRepository
			.summarizeActiveParticipants(groupId, pageIds, currentUserId)
			.stream()
			.collect(Collectors.toMap(MeetingParticipantRepository.ParticipantStats::getMeetingId,
					Function.identity()));
		Map<Long, MeetingVoteRepository.VoteStats> voteStatsByMeetingId = this.meetingVoteRepository
			.summarizeActiveVotes(groupId, pageIds, currentUserId)
			.stream()
			.collect(Collectors.toMap(MeetingVoteRepository.VoteStats::getMeetingId, Function.identity()));
		Map<Long, Long> slotCountsByMeetingId = this.meetingTimeSlotRepository.countByMeetingIdIn(pageIds)
			.stream()
			.collect(Collectors.toMap(MeetingTimeSlotRepository.SlotCount::getMeetingId,
					MeetingTimeSlotRepository.SlotCount::getSlotCount));

		List<MeetingSummaryResponse> items = new ArrayList<>(pageIds.size());
		for (Long id : pageIds) {
			MeetingRepository.MeetingListRow row = rowsById.get(id);
			if (row == null) {
				throw new IllegalStateException("Không tìm thấy thông tin cuộc họp " + id);
			}
			MeetingParticipantRepository.ParticipantStats participantStats = participantStatsByMeetingId.get(id);
			int totalInvited = (participantStats != null) ? Math.toIntExact(participantStats.getTotalInvited()) : 0;
			boolean isInvited = (participantStats != null) && (participantStats.getCurrentUserCount() > 0);
			MeetingVoteRepository.VoteStats voteStats = voteStatsByMeetingId.get(id);
			int totalVoted = (voteStats != null) ? Math.toIntExact(voteStats.getTotalVoted()) : 0;
			boolean hasMyVote = (voteStats != null) && (voteStats.getCurrentUserVoteCount() > 0);
			int slotCount = Math.toIntExact(slotCountsByMeetingId.getOrDefault(id, 0L));
			MeetingUserSummaryResponse creator = new MeetingUserSummaryResponse(row.getCreatorId(),
					row.getCreatorFullName());
			items.add(new MeetingSummaryResponse(row.getId(), row.getGroupId(), row.getTitle(), row.getDescription(),
					row.getStatus(), row.getExternalLink(), row.getConfirmedStartTime(), row.getConfirmedEndTime(),
					creator, totalInvited, totalVoted, hasMyVote, slotCount, isInvited, row.getCreatedAt()));
		}
		return new PageResponse<>(items, page, size, totalItems, totalPages);
	}

	/**
	 * Xem chi tiết một cuộc họp của nhóm (UC15, FR-22, #31). Danh sách người tham gia chỉ gồm thành viên hiện còn
	 * thuộc nhóm, riêng {@code creator} luôn được trả về kể cả khi người tạo đã rời nhóm.
	 */
	@Transactional(readOnly = true)
	public MeetingDetailResponse getMeetingDetail(Long groupId, Long meetingId, Long currentUserId) {
		this.groupAccessService.requireMember(groupId, currentUserId);

		Meeting meeting = this.meetingRepository.findByIdAndGroupId(meetingId, groupId)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND, "Không tìm thấy cuộc họp"));

		List<MeetingTimeSlot> orderedSlots = this.meetingTimeSlotRepository
			.findByMeetingIdOrderByStartTimeAscEndTimeAscIdAsc(meetingId);
		Set<Long> rawParticipantIds = this.meetingParticipantRepository.findByMeetingId(meetingId)
			.stream()
			.map(MeetingParticipant::getUserId)
			.collect(Collectors.toCollection(LinkedHashSet::new));
		Set<Long> activeParticipantIds = rawParticipantIds.isEmpty() ? Set.of()
				: this.groupAccessService.filterMemberIds(groupId, rawParticipantIds);

		Set<Long> userIdsToLoad = new LinkedHashSet<>(activeParticipantIds);
		userIdsToLoad.add(meeting.getCreatorId());
		Map<Long, User> usersById = loadUsersById(userIdsToLoad);

		return buildDetailResponse(meeting, currentUserId, activeParticipantIds, orderedSlots, usersById);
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

	/**
	 * Tổng hợp bình chọn và gợi ý khung giờ phù hợp nhất cho cuộc họp (UC14, #29). Hỗ trợ cả cuộc họp đang bình
	 * chọn lẫn đã chốt lịch; mọi thành viên hiện tại của nhóm đều xem được và không làm đổi trạng thái cuộc họp.
	 */
	@Transactional(readOnly = true)
	public MeetingVotesSummaryResponse getVoteSummary(Long groupId, Long meetingId, Long currentUserId) {
		this.groupAccessService.requireMember(groupId, currentUserId);

		Meeting meeting = this.meetingRepository.findByIdAndGroupId(meetingId, groupId)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND, "Không tìm thấy cuộc họp"));

		List<MeetingTimeSlot> orderedSlots = this.meetingTimeSlotRepository
			.findByMeetingIdOrderByStartTimeAscEndTimeAscIdAsc(meetingId);
		Set<Long> participantIds = this.meetingParticipantRepository.findByMeetingId(meetingId)
			.stream()
			.map(MeetingParticipant::getUserId)
			.collect(Collectors.toCollection(LinkedHashSet::new));

		List<Long> slotIds = orderedSlots.stream().map(MeetingTimeSlot::getId).toList();
		List<MeetingVote> rawVotes = slotIds.isEmpty() ? List.of() : this.meetingVoteRepository.findBySlotIdIn(slotIds);

		Set<Long> candidateUserIds = new LinkedHashSet<>(participantIds);
		rawVotes.stream().map(MeetingVote::getUserId).forEach(candidateUserIds::add);
		Set<Long> activeMemberIds = candidateUserIds.isEmpty() ? Set.of()
				: this.groupAccessService.filterMemberIds(groupId, candidateUserIds);

		Set<Long> activeParticipantIds = participantIds.stream()
			.filter(activeMemberIds::contains)
			.collect(Collectors.toCollection(LinkedHashSet::new));
		Set<Long> activeVoterIds = new LinkedHashSet<>();
		Map<Long, Set<Long>> voterIdsBySlotId = new HashMap<>();
		Set<Long> myVotedSlotIds = new HashSet<>();
		for (MeetingVote vote : rawVotes) {
			Long voterId = vote.getUserId();
			if (!activeMemberIds.contains(voterId)) {
				continue;
			}
			activeVoterIds.add(voterId);
			voterIdsBySlotId.computeIfAbsent(vote.getSlotId(), (ignored) -> new LinkedHashSet<>()).add(voterId);
			if (voterId.equals(currentUserId)) {
				myVotedSlotIds.add(vote.getSlotId());
			}
		}

		Set<Long> activeUserIds = new LinkedHashSet<>(activeParticipantIds);
		activeUserIds.addAll(activeVoterIds);
		Map<Long, User> usersById = loadUsersById(activeUserIds);

		List<Long> mySelectedSlotIds = orderedSlots.stream()
			.map(MeetingTimeSlot::getId)
			.filter(myVotedSlotIds::contains)
			.toList();

		Comparator<MeetingUserSummaryResponse> userComparator = vietnameseUserComparator();
		Comparator<MeetingVoteParticipantResponse> participantComparator = vietnameseParticipantComparator();
		List<MeetingVoteParticipantResponse> participants = activeParticipantIds.stream()
			.map((userId) -> {
				MeetingUserSummaryResponse summary = toUserSummary(usersById, userId);
				return new MeetingVoteParticipantResponse(summary.id(), summary.fullName(),
						activeVoterIds.contains(userId));
			})
			.sorted(participantComparator)
			.toList();

		int maxVoteCount = orderedSlots.stream()
			.mapToInt((slot) -> voterIdsBySlotId.getOrDefault(slot.getId(), Set.of()).size())
			.max()
			.orElse(0);

		List<MeetingVoteTimeSlotResponse> timeSlots = orderedSlots.stream().map((slot) -> {
			Set<Long> slotVoterIds = voterIdsBySlotId.getOrDefault(slot.getId(), Set.of());
			List<MeetingUserSummaryResponse> voters = slotVoterIds.stream()
				.map((userId) -> toUserSummary(usersById, userId))
				.sorted(userComparator)
				.toList();
			int voteCount = voters.size();
			boolean isSuggested = (maxVoteCount > 0) && (voteCount == maxVoteCount);
			return new MeetingVoteTimeSlotResponse(slot.getId(), slot.getStartTime(), slot.getEndTime(), voteCount,
					voters, isSuggested);
		}).toList();

		return new MeetingVotesSummaryResponse(meeting.getId(), meeting.getStatus(), activeParticipantIds.size(),
				activeVoterIds.size(), mySelectedSlotIds, participants, timeSlots);
	}

	/**
	 * Chốt lịch họp chính thức (UC15, #30). Chỉ người tạo cuộc họp hoặc Trưởng nhóm mới được chốt bất kỳ khung
	 * giờ chưa kết thúc nào của cuộc họp; khóa dòng {@code meetings} để chống tranh chấp với request chốt hoặc
	 * bình chọn đồng thời.
	 */
	@Transactional
	public MeetingDetailResponse confirmMeeting(Long groupId, Long meetingId, Long currentUserId,
			ConfirmMeetingRequest request) {
		GroupMembership membership = this.groupAccessService.requireMember(groupId, currentUserId);

		Meeting meeting = this.meetingRepository.findByIdAndGroupIdForUpdate(meetingId, groupId)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND, "Không tìm thấy cuộc họp"));

		if (!membership.isLeader() && !meeting.getCreatorId().equals(currentUserId)) {
			throw new BusinessException(CommonErrorCode.FORBIDDEN,
					"Chỉ người tạo cuộc họp hoặc Trưởng nhóm được chốt lịch");
		}

		if (meeting.getStatus() == MeetingStatus.CONFIRMED) {
			throw new BusinessException(MeetingErrorCode.MEETING_ALREADY_CONFIRMED,
					"Cuộc họp đã chốt lịch, không thể chốt lại");
		}

		List<MeetingTimeSlot> orderedSlots = this.meetingTimeSlotRepository
			.findByMeetingIdOrderByStartTimeAscEndTimeAscIdAsc(meetingId);
		MeetingTimeSlot confirmedSlot = orderedSlots.stream()
			.filter((slot) -> slot.getId().equals(request.confirmedSlotId()))
			.findFirst()
			.orElseThrow(() -> new BusinessException(MeetingErrorCode.INVALID_SLOT_SELECTION));

		Instant now = Instant.now(this.clock).truncatedTo(ChronoUnit.MICROS);
		if (!confirmedSlot.getEndTime().isAfter(now)) {
			throw new BusinessException(MeetingErrorCode.INVALID_TIME_SLOT, "Khung giờ được chọn đã kết thúc");
		}

		String resolvedExternalLink = resolveExternalLink(meeting.getExternalLink(), request.externalLink());
		meeting.confirm(confirmedSlot.getId(), resolvedExternalLink, now);
		this.meetingRepository.save(meeting);

		Set<Long> participantIds = this.meetingParticipantRepository.findByMeetingId(meetingId)
			.stream()
			.map(MeetingParticipant::getUserId)
			.collect(Collectors.toCollection(LinkedHashSet::new));
		Set<Long> activeParticipantIds = participantIds.isEmpty() ? Set.of()
				: this.groupAccessService.filterMemberIds(groupId, participantIds);

		// Nạp đủ cả người tạo (kể cả khi đã rời nhóm) và người chốt lịch (LEADER có thể không được mời)
		Set<Long> userIdsToLoad = new LinkedHashSet<>(activeParticipantIds);
		userIdsToLoad.add(meeting.getCreatorId());
		userIdsToLoad.add(currentUserId);
		Map<Long, User> usersById = loadUsersById(userIdsToLoad);

		MeetingUserSummaryResponse actor = toUserSummary(usersById, currentUserId);
		Set<Long> recipients = activeParticipantIds.stream()
			.filter((id) -> !id.equals(currentUserId))
			.collect(Collectors.toUnmodifiableSet());
		if (!recipients.isEmpty()) {
			this.eventPublisher.publishEvent(new MeetingConfirmedEvent(meeting.getId(), groupId, meeting.getTitle(),
					confirmedSlot.getId(), confirmedSlot.getStartTime(), confirmedSlot.getEndTime(), actor.id(),
					actor.fullName(), recipients));
		}

		return buildDetailResponse(meeting, currentUserId, activeParticipantIds, orderedSlots, usersById);
	}

	private static String resolveExternalLink(String currentLink, String requestedLink) {
		if (requestedLink == null) {
			return currentLink;
		}
		return requestedLink.isEmpty() ? null : requestedLink;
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
		Instant confirmedStartTime = null;
		Instant confirmedEndTime = null;
		if (meeting.getConfirmedSlotId() != null) {
			MeetingTimeSlot confirmedSlot = orderedSlots.stream()
				.filter((slot) -> slot.getId().equals(meeting.getConfirmedSlotId()))
				.findFirst()
				.orElseThrow(() -> new IllegalStateException(
						"Không tìm thấy khung giờ đã chốt " + meeting.getConfirmedSlotId()));
			confirmedStartTime = confirmedSlot.getStartTime();
			confirmedEndTime = confirmedSlot.getEndTime();
		}

		List<MeetingUserSummaryResponse> participants = activeParticipantIds.stream()
			.map((userId) -> toUserSummary(usersById, userId))
			.sorted(vietnameseUserComparator())
			.toList();
		List<TimeSlotResponse> timeSlots = orderedSlots.stream().map(TimeSlotResponse::from).toList();
		return new MeetingDetailResponse(meeting.getId(), meeting.getGroupId(), meeting.getTitle(),
				meeting.getDescription(), meeting.getExternalLink(), meeting.getStatus(), meeting.getConfirmedSlotId(),
				confirmedStartTime, confirmedEndTime, toUserSummary(usersById, meeting.getCreatorId()),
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
		return Comparator.comparing(MeetingUserSummaryResponse::fullName, vietnameseNameComparator())
			.thenComparing(MeetingUserSummaryResponse::id);
	}

	private static Comparator<MeetingVoteParticipantResponse> vietnameseParticipantComparator() {
		return Comparator.comparing(MeetingVoteParticipantResponse::fullName, vietnameseNameComparator())
			.thenComparing(MeetingVoteParticipantResponse::id);
	}

	private static Comparator<String> vietnameseNameComparator() {
		Collator collator = Collator.getInstance(Locale.of("vi", "VN"));
		collator.setStrength(Collator.TERTIARY);
		return (first, second) -> {
			int cmp = collator.compare(first, second);
			return (cmp != 0) ? cmp : first.compareTo(second);
		};
	}

	private record NormalizedSlot(Instant startTime, Instant endTime) {

	}

}
