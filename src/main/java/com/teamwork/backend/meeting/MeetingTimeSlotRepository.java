package com.teamwork.backend.meeting;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface MeetingTimeSlotRepository extends JpaRepository<MeetingTimeSlot, Long> {

	List<MeetingTimeSlot> findByMeetingIdOrderByStartTimeAscEndTimeAscIdAsc(Long meetingId);

}
