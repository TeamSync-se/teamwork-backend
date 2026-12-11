package com.teamwork.backend.meeting;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MeetingParticipantRepository extends JpaRepository<MeetingParticipant, Long> {

	List<MeetingParticipant> findByMeetingId(Long meetingId);

	boolean existsByMeetingIdAndUserId(Long meetingId, Long userId);

	@Query("""
			SELECT mp.meetingId AS meetingId,
				COUNT(mp.id) AS totalInvited,
				SUM(CASE WHEN mp.userId = :currentUserId THEN 1L ELSE 0L END) AS currentUserCount
			FROM MeetingParticipant mp
			JOIN GroupMember gm ON gm.group.id = :groupId AND gm.user.id = mp.userId
			WHERE mp.meetingId IN :meetingIds
			GROUP BY mp.meetingId
			""")
	List<ParticipantStats> summarizeActiveParticipants(@Param("groupId") Long groupId,
			@Param("meetingIds") Collection<Long> meetingIds, @Param("currentUserId") Long currentUserId);

	interface ParticipantStats {

		Long getMeetingId();

		long getTotalInvited();

		long getCurrentUserCount();

	}

}
