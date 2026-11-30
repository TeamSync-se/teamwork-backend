package com.teamwork.backend.meeting;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Khung giờ đề xuất của một cuộc họp, ánh xạ bảng {@code meeting_time_slots}.
 */
@Entity
@Table(name = "meeting_time_slots")
public class MeetingTimeSlot {

	public static final String UNIQUE_MEETING_RANGE_CONSTRAINT = "uq_meeting_time_slots_meeting_range";

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "meeting_id", nullable = false, updatable = false)
	private Long meetingId;

	@Column(name = "start_time", nullable = false, updatable = false)
	private Instant startTime;

	@Column(name = "end_time", nullable = false, updatable = false)
	private Instant endTime;

	protected MeetingTimeSlot() {
	}

	public MeetingTimeSlot(Long meetingId, Instant startTime, Instant endTime) {
		this.meetingId = meetingId;
		this.startTime = startTime.truncatedTo(ChronoUnit.MICROS);
		this.endTime = endTime.truncatedTo(ChronoUnit.MICROS);
	}

	public Long getId() {
		return this.id;
	}

	public Long getMeetingId() {
		return this.meetingId;
	}

	public Instant getStartTime() {
		return this.startTime;
	}

	public Instant getEndTime() {
		return this.endTime;
	}

}
