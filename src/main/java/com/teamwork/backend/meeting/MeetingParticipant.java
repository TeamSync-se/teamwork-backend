package com.teamwork.backend.meeting;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Thành viên được mời tham gia cuộc họp, ánh xạ bảng {@code meeting_participants}.
 */
@Entity
@Table(name = "meeting_participants")
public class MeetingParticipant {

	public static final String UNIQUE_MEETING_USER_CONSTRAINT = "uq_meeting_participants_meeting_user";

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "meeting_id", nullable = false, updatable = false)
	private Long meetingId;

	@Column(name = "user_id", nullable = false, updatable = false)
	private Long userId;

	protected MeetingParticipant() {
	}

	public MeetingParticipant(Long meetingId, Long userId) {
		this.meetingId = meetingId;
		this.userId = userId;
	}

	public Long getId() {
		return this.id;
	}

	public Long getMeetingId() {
		return this.meetingId;
	}

	public Long getUserId() {
		return this.userId;
	}

}
