package com.teamwork.backend.meeting;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import com.teamwork.backend.common.access.GroupAccessService;
import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.common.error.CommonErrorCode;
import com.teamwork.backend.meeting.dto.CheckMeetingConflictsRequest;
import com.teamwork.backend.meeting.dto.MeetingConflictCheckResponse;
import com.teamwork.backend.meeting.dto.MeetingConflictCheckSlotResponse;
import com.teamwork.backend.meeting.dto.MeetingConflictItemResponse;
import com.teamwork.backend.meeting.dto.MeetingConflictSlotResponse;
import com.teamwork.backend.meeting.dto.MeetingConflictsResponse;
import com.teamwork.backend.meeting.dto.MeetingUserSummaryResponse;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Dịch vụ chỉ đọc phát hiện và cảnh báo mềm các cuộc họp trùng lịch trong cùng nhóm (#40).
 */
@Service
public class MeetingConflictService {

	private final MeetingRepository meetingRepository;

	private final MeetingTimeSlotRepository meetingTimeSlotRepository;

	private final MeetingParticipantRepository meetingParticipantRepository;

	private final GroupAccessService groupAccessService;

	private final Clock clock;

	public MeetingConflictService(MeetingRepository meetingRepository,
			MeetingTimeSlotRepository meetingTimeSlotRepository,
			MeetingParticipantRepository meetingParticipantRepository,
			GroupAccessService groupAccessService,
			Clock clock) {
		this.meetingRepository = meetingRepository;
		this.meetingTimeSlotRepository = meetingTimeSlotRepository;
		this.meetingParticipantRepository = meetingParticipantRepository;
		this.groupAccessService = groupAccessService;
		this.clock = clock;
	}

	/**
	 * Kiểm tra cảnh báo trùng lịch cho các khung giờ dự kiến trước khi tạo cuộc họp (UC13 kịch bản phụ 4a, #40).
	 * Người gọi luôn được tự động bổ sung vào danh sách thành viên cần kiểm tra như #27.
	 */
	@Transactional(readOnly = true)
	public MeetingConflictCheckResponse checkPlannedConflicts(Long groupId, Long currentUserId,
			CheckMeetingConflictsRequest request) {
		this.groupAccessService.requireMember(groupId, currentUserId);

		Instant now = Instant.now(this.clock).truncatedTo(ChronoUnit.MICROS);
		List<MeetingService.NormalizedSlot> normalizedSlots = MeetingService
			.validateAndNormalizeSlots(request.timeSlots(), now);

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

		Instant minStartTime = normalizedSlots.getFirst().startTime();
		Instant maxEndTime = normalizedSlots.getFirst().endTime();
		for (int i = 1; i < normalizedSlots.size(); i++) {
			MeetingService.NormalizedSlot slot = normalizedSlots.get(i);
			if (slot.startTime().isBefore(minStartTime)) {
				minStartTime = slot.startTime();
			}
			if (slot.endTime().isAfter(maxEndTime)) {
				maxEndTime = slot.endTime();
			}
		}

		List<MeetingRepository.ConfirmedParticipantScheduleRow> candidateRows = this.meetingRepository
			.findOverlappingConfirmedSchedules(groupId, participantIds, now, minStartTime, maxEndTime);

		Comparator<MeetingConflictItemResponse> comparator = conflictItemComparator();
		List<MeetingConflictCheckSlotResponse> slotResponses = new ArrayList<>(normalizedSlots.size());
		boolean hasConflicts = false;
		for (int i = 0; i < normalizedSlots.size(); i++) {
			MeetingService.NormalizedSlot slot = normalizedSlots.get(i);
			List<MeetingConflictItemResponse> conflicts = findConflictsForRange(candidateRows, slot.startTime(),
					slot.endTime(), comparator);
			boolean hasConflict = !conflicts.isEmpty();
			if (hasConflict) {
				hasConflicts = true;
			}
			slotResponses.add(new MeetingConflictCheckSlotResponse(i, slot.startTime(), slot.endTime(), hasConflict,
					conflicts));
		}

		return new MeetingConflictCheckResponse(hasConflicts, slotResponses);
	}

	/**
	 * Kiểm tra cảnh báo trùng lịch cho một cuộc họp hiện có trong nhóm (UC15 bước 3 & 3a, #40). Luôn loại trừ
	 * chính {@code meetingId} và chỉ tính các thành viên trong {@code meeting_participants} hiện còn thuộc nhóm.
	 */
	@Transactional(readOnly = true)
	public MeetingConflictsResponse getMeetingConflicts(Long groupId, Long meetingId, Long currentUserId) {
		this.groupAccessService.requireMember(groupId, currentUserId);

		Meeting meeting = this.meetingRepository.findByIdAndGroupId(meetingId, groupId)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND, "Không tìm thấy cuộc họp"));

		List<MeetingTimeSlot> slotsToReturn;
		if (meeting.getStatus() == MeetingStatus.CONFIRMED) {
			if (meeting.getConfirmedSlotId() == null) {
				throw new IllegalStateException("Cuộc họp đã chốt lịch nhưng thiếu khung giờ chính thức " + meetingId);
			}
			MeetingTimeSlot confirmedSlot = this.meetingTimeSlotRepository
				.findByIdAndMeetingId(meeting.getConfirmedSlotId(), meetingId)
				.orElseThrow(() -> new IllegalStateException(
						"Không tìm thấy khung giờ đã chốt " + meeting.getConfirmedSlotId()));
			slotsToReturn = List.of(confirmedSlot);
		}
		else {
			slotsToReturn = this.meetingTimeSlotRepository
				.findByMeetingIdOrderByStartTimeAscEndTimeAscIdAsc(meetingId);
		}

		Set<Long> rawParticipantIds = this.meetingParticipantRepository.findByMeetingId(meetingId)
			.stream()
			.map(MeetingParticipant::getUserId)
			.collect(Collectors.toCollection(LinkedHashSet::new));
		Set<Long> activeParticipantIds = rawParticipantIds.isEmpty() ? Set.of()
				: this.groupAccessService.filterMemberIds(groupId, rawParticipantIds);

		Instant now = Instant.now(this.clock).truncatedTo(ChronoUnit.MICROS);
		List<MeetingTimeSlot> checkableSlots = slotsToReturn.stream()
			.filter((slot) -> slot.getEndTime().isAfter(now))
			.toList();

		List<MeetingRepository.ConfirmedParticipantScheduleRow> candidateRows = List.of();
		if (!activeParticipantIds.isEmpty() && !checkableSlots.isEmpty()) {
			Instant minStartTime = checkableSlots.getFirst().getStartTime();
			Instant maxEndTime = checkableSlots.getFirst().getEndTime();
			for (int i = 1; i < checkableSlots.size(); i++) {
				MeetingTimeSlot slot = checkableSlots.get(i);
				if (slot.getStartTime().isBefore(minStartTime)) {
					minStartTime = slot.getStartTime();
				}
				if (slot.getEndTime().isAfter(maxEndTime)) {
					maxEndTime = slot.getEndTime();
				}
			}
			candidateRows = this.meetingRepository.findOverlappingConfirmedSchedulesExcluding(groupId, meetingId,
					activeParticipantIds, now, minStartTime, maxEndTime);
		}

		Comparator<MeetingConflictItemResponse> comparator = conflictItemComparator();
		List<MeetingConflictSlotResponse> slotResponses = new ArrayList<>(slotsToReturn.size());
		boolean hasConflicts = false;
		for (MeetingTimeSlot slot : slotsToReturn) {
			List<MeetingConflictItemResponse> conflicts = (!slot.getEndTime().isAfter(now) || candidateRows.isEmpty())
					? List.of()
					: findConflictsForRange(candidateRows, slot.getStartTime(), slot.getEndTime(), comparator);
			boolean hasConflict = !conflicts.isEmpty();
			if (hasConflict) {
				hasConflicts = true;
			}
			slotResponses.add(new MeetingConflictSlotResponse(slot.getId(), slot.getStartTime(), slot.getEndTime(),
					hasConflict, conflicts));
		}

		return new MeetingConflictsResponse(meeting.getId(), meeting.getStatus(), hasConflicts, slotResponses);
	}

	private static List<MeetingConflictItemResponse> findConflictsForRange(
			List<MeetingRepository.ConfirmedParticipantScheduleRow> candidateRows, Instant startTime, Instant endTime,
			Comparator<MeetingConflictItemResponse> comparator) {
		return candidateRows.stream()
			.filter((row) -> startTime.isBefore(row.getConfirmedEndTime())
					&& row.getConfirmedStartTime().isBefore(endTime))
			.map((row) -> new MeetingConflictItemResponse(
					new MeetingUserSummaryResponse(row.getUserId(), row.getUserFullName()),
					row.getConflictingMeetingId(), row.getConflictingMeetingTitle(), row.getConfirmedStartTime(),
					row.getConfirmedEndTime()))
			.sorted(comparator)
			.toList();
	}

	static Comparator<MeetingConflictItemResponse> conflictItemComparator() {
		Comparator<String> vietnameseName = MeetingService.vietnameseNameComparator();
		return Comparator.comparing(MeetingConflictItemResponse::confirmedStartTime)
			.thenComparing(MeetingConflictItemResponse::confirmedEndTime)
			.thenComparing((item) -> item.user().fullName(), vietnameseName)
			.thenComparing((item) -> item.user().id())
			.thenComparing(MeetingConflictItemResponse::conflictingMeetingId);
	}

}
