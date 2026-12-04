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
 * Lựa chọn bình chọn khung giờ họp của một thành viên, ánh xạ bảng {@code meeting_votes}.
 * <p>
 * Thời điểm tạo có kiểu {@code TIMESTAMPTZ}, chuẩn hóa lưu theo giờ UTC.
 */
@Entity
@Table(name = "meeting_votes")
public class MeetingVote {

	public static final String UNIQUE_SLOT_USER_CONSTRAINT = "uq_meeting_votes_slot_user";

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "slot_id", nullable = false, updatable = false)
	private Long slotId;

	@Column(name = "user_id", nullable = false, updatable = false)
	private Long userId;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	protected MeetingVote() {
	}

	public MeetingVote(Long slotId, Long userId, Instant createdAt) {
		this.slotId = slotId;
		this.userId = userId;
		this.createdAt = createdAt.truncatedTo(ChronoUnit.MICROS);
	}

	public Long getId() {
		return this.id;
	}

	public Long getSlotId() {
		return this.slotId;
	}

	public Long getUserId() {
		return this.userId;
	}

	public Instant getCreatedAt() {
		return this.createdAt;
	}

}
