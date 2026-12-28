package com.teamwork.backend.meeting;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MeetingTimeSlotRepository extends JpaRepository<MeetingTimeSlot, Long> {

	Optional<MeetingTimeSlot> findByIdAndMeetingId(Long id, Long meetingId);

	List<MeetingTimeSlot> findByMeetingIdOrderByStartTimeAscEndTimeAscIdAsc(Long meetingId);

	@Query("""
			SELECT s.meetingId AS meetingId,
				COUNT(s.id) AS slotCount
			FROM MeetingTimeSlot s
			WHERE s.meetingId IN :meetingIds
			GROUP BY s.meetingId
			""")
	List<SlotCount> countByMeetingIdIn(@Param("meetingIds") Collection<Long> meetingIds);

	interface SlotCount {

		Long getMeetingId();

		long getSlotCount();

	}

}
