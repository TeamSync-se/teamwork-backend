package com.teamwork.backend.meeting;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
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

	@Query(value = """
			SELECT COUNT(*)
			FROM meetings m
			LEFT JOIN meeting_time_slots cs ON cs.id = m.confirmed_slot_id
			WHERE m.group_id = :groupId
			  AND (
			      :filter = 'ALL'
			      OR (:filter = 'VOTING' AND m.status = 'VOTING')
			      OR (:filter = 'CONFIRMED' AND m.status = 'CONFIRMED')
			      OR (:filter = 'UPCOMING' AND m.status = 'CONFIRMED' AND cs.end_time > :now)
			      OR (:filter = 'PAST' AND m.status = 'CONFIRMED' AND cs.end_time <= :now)
			      OR (:filter = 'DEFAULT' AND (m.status = 'VOTING' OR (m.status = 'CONFIRMED' AND cs.end_time > :now)))
			  )
			""", nativeQuery = true)
	long countByGroupAndFilter(@Param("groupId") Long groupId, @Param("filter") String filter,
			@Param("now") Instant now);

	@Query(value = """
			SELECT m.id
			FROM meetings m
			LEFT JOIN meeting_time_slots cs ON cs.id = m.confirmed_slot_id
			WHERE m.group_id = :groupId
			  AND (
			      :filter = 'ALL'
			      OR (:filter = 'VOTING' AND m.status = 'VOTING')
			      OR (:filter = 'CONFIRMED' AND m.status = 'CONFIRMED')
			      OR (:filter = 'UPCOMING' AND m.status = 'CONFIRMED' AND cs.end_time > :now)
			      OR (:filter = 'PAST' AND m.status = 'CONFIRMED' AND cs.end_time <= :now)
			      OR (:filter = 'DEFAULT' AND (m.status = 'VOTING' OR (m.status = 'CONFIRMED' AND cs.end_time > :now)))
			  )
			ORDER BY
			    CASE WHEN m.status = 'CONFIRMED' AND cs.end_time <= :now THEN 1 ELSE 0 END ASC,
			    CASE WHEN m.status = 'CONFIRMED' AND cs.end_time <= :now THEN NULL
			         ELSE COALESCE(cs.start_time, (SELECT MIN(s.start_time) FROM meeting_time_slots s WHERE s.meeting_id = m.id))
			    END ASC NULLS LAST,
			    CASE WHEN m.status = 'CONFIRMED' AND cs.end_time <= :now THEN NULL
			         ELSE m.created_at
			    END ASC NULLS LAST,
			    CASE WHEN m.status = 'CONFIRMED' AND cs.end_time <= :now THEN NULL
			         ELSE m.id
			    END ASC NULLS LAST,
			    CASE WHEN m.status = 'CONFIRMED' AND cs.end_time <= :now THEN cs.start_time
			         ELSE NULL
			    END DESC NULLS LAST,
			    CASE WHEN m.status = 'CONFIRMED' AND cs.end_time <= :now THEN m.id
			         ELSE NULL
			    END DESC NULLS LAST
			LIMIT :limit OFFSET :offset
			""", nativeQuery = true)
	List<Long> findPageIdsByGroupAndFilter(@Param("groupId") Long groupId, @Param("filter") String filter,
			@Param("now") Instant now, @Param("limit") int limit, @Param("offset") long offset);

	@Query("""
			SELECT m.id AS id,
				m.groupId AS groupId,
				m.title AS title,
				m.description AS description,
				m.status AS status,
				m.externalLink AS externalLink,
				cs.startTime AS confirmedStartTime,
				cs.endTime AS confirmedEndTime,
				u.id AS creatorId,
				u.fullName AS creatorFullName,
				m.createdAt AS createdAt
			FROM Meeting m
			JOIN User u ON u.id = m.creatorId
			LEFT JOIN MeetingTimeSlot cs ON cs.id = m.confirmedSlotId
			WHERE m.id IN :meetingIds
			""")
	List<MeetingListRow> findListRowsByIdIn(@Param("meetingIds") Collection<Long> meetingIds);

	@Query("""
			SELECT u.id AS userId,
				u.fullName AS userFullName,
				m.id AS conflictingMeetingId,
				m.title AS conflictingMeetingTitle,
				cs.startTime AS confirmedStartTime,
				cs.endTime AS confirmedEndTime
			FROM Meeting m
			JOIN MeetingTimeSlot cs ON cs.id = m.confirmedSlotId
			JOIN MeetingParticipant mp ON mp.meetingId = m.id
			JOIN User u ON u.id = mp.userId
			WHERE m.groupId = :groupId
			  AND m.status = com.teamwork.backend.meeting.MeetingStatus.CONFIRMED
			  AND mp.userId IN :userIds
			  AND cs.endTime > :now
			  AND cs.startTime < :maxEndTime
			  AND cs.endTime > :minStartTime
			""")
	List<ConfirmedParticipantScheduleRow> findOverlappingConfirmedSchedules(
			@Param("groupId") Long groupId,
			@Param("userIds") Collection<Long> userIds,
			@Param("now") Instant now,
			@Param("minStartTime") Instant minStartTime,
			@Param("maxEndTime") Instant maxEndTime);

	@Query("""
			SELECT u.id AS userId,
				u.fullName AS userFullName,
				m.id AS conflictingMeetingId,
				m.title AS conflictingMeetingTitle,
				cs.startTime AS confirmedStartTime,
				cs.endTime AS confirmedEndTime
			FROM Meeting m
			JOIN MeetingTimeSlot cs ON cs.id = m.confirmedSlotId
			JOIN MeetingParticipant mp ON mp.meetingId = m.id
			JOIN User u ON u.id = mp.userId
			WHERE m.groupId = :groupId
			  AND m.id <> :excludeMeetingId
			  AND m.status = com.teamwork.backend.meeting.MeetingStatus.CONFIRMED
			  AND mp.userId IN :userIds
			  AND cs.endTime > :now
			  AND cs.startTime < :maxEndTime
			  AND cs.endTime > :minStartTime
			""")
	List<ConfirmedParticipantScheduleRow> findOverlappingConfirmedSchedulesExcluding(
			@Param("groupId") Long groupId,
			@Param("excludeMeetingId") Long excludeMeetingId,
			@Param("userIds") Collection<Long> userIds,
			@Param("now") Instant now,
			@Param("minStartTime") Instant minStartTime,
			@Param("maxEndTime") Instant maxEndTime);

	interface ConfirmedParticipantScheduleRow {

		Long getUserId();

		String getUserFullName();

		Long getConflictingMeetingId();

		String getConflictingMeetingTitle();

		Instant getConfirmedStartTime();

		Instant getConfirmedEndTime();

	}

	interface MeetingListRow {

		Long getId();

		Long getGroupId();

		String getTitle();

		String getDescription();

		MeetingStatus getStatus();

		String getExternalLink();

		Instant getConfirmedStartTime();

		Instant getConfirmedEndTime();

		Long getCreatorId();

		String getCreatorFullName();

		Instant getCreatedAt();

	}

}
