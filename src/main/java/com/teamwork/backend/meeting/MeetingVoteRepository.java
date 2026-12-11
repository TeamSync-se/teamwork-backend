package com.teamwork.backend.meeting;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MeetingVoteRepository extends JpaRepository<MeetingVote, Long> {

	List<MeetingVote> findBySlotIdIn(Collection<Long> slotIds);

	List<MeetingVote> findByUserIdAndSlotIdIn(Long userId, Collection<Long> slotIds);

	@Modifying(flushAutomatically = true)
	@Query("DELETE FROM MeetingVote v WHERE v.userId = :userId AND v.slotId IN :slotIds")
	void deleteByUserIdAndSlotIdIn(@Param("userId") Long userId, @Param("slotIds") Collection<Long> slotIds);

	@Query("""
			SELECT s.meetingId AS meetingId,
				COUNT(DISTINCT v.userId) AS totalVoted,
				SUM(CASE WHEN v.userId = :currentUserId THEN 1L ELSE 0L END) AS currentUserVoteCount
			FROM MeetingVote v
			JOIN MeetingTimeSlot s ON s.id = v.slotId
			JOIN GroupMember gm ON gm.group.id = :groupId AND gm.user.id = v.userId
			WHERE s.meetingId IN :meetingIds
			GROUP BY s.meetingId
			""")
	List<VoteStats> summarizeActiveVotes(@Param("groupId") Long groupId,
			@Param("meetingIds") Collection<Long> meetingIds, @Param("currentUserId") Long currentUserId);

	interface VoteStats {

		Long getMeetingId();

		long getTotalVoted();

		long getCurrentUserVoteCount();

	}

}
