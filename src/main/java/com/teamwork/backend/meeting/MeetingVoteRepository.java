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

}
