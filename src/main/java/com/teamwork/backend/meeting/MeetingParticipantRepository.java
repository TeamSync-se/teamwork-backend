package com.teamwork.backend.meeting;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface MeetingParticipantRepository extends JpaRepository<MeetingParticipant, Long> {

	List<MeetingParticipant> findByMeetingId(Long meetingId);

	boolean existsByMeetingIdAndUserId(Long meetingId, Long userId);

}
