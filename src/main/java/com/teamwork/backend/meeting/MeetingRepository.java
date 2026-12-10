package com.teamwork.backend.meeting;

import java.util.Optional;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MeetingRepository extends JpaRepository<Meeting, Long> {

	Optional<Meeting> findByIdAndGroupId(Long id, Long groupId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT m FROM Meeting m WHERE m.id = :id AND m.groupId = :groupId")
	Optional<Meeting> findByIdAndGroupIdForUpdate(@Param("id") Long id, @Param("groupId") Long groupId);

}
