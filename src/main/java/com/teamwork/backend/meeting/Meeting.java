package com.teamwork.backend.meeting;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Cuộc họp thuộc nhóm, ánh xạ bảng {@code meetings}.
 * <p>
 * Các cột thời điểm đều có kiểu {@code TIMESTAMPTZ} và được chuẩn hóa lưu theo giờ UTC.
 */
@Entity
@Table(name = "meetings")
public class Meeting {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "group_id", nullable = false, updatable = false)
	private Long groupId;

	@Column(name = "creator_id", nullable = false, updatable = false)
	private Long creatorId;

	@Column(name = "title", nullable = false, length = 200)
	private String title;

	@Column(name = "description", columnDefinition = "TEXT")
	private String description;

	@Column(name = "external_link", length = 500)
	private String externalLink;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 20)
	private MeetingStatus status;

	@Column(name = "confirmed_slot_id")
	private Long confirmedSlotId;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected Meeting() {
	}

	public Meeting(Long groupId, Long creatorId, String title, String description, String externalLink, Instant now) {
		Instant timestamp = now.truncatedTo(ChronoUnit.SECONDS);
		this.groupId = groupId;
		this.creatorId = creatorId;
		this.title = title;
		this.description = description;
		this.externalLink = externalLink;
		this.status = MeetingStatus.VOTING;
		this.createdAt = timestamp;
		this.updatedAt = timestamp;
	}

	/**
	 * Chốt lịch họp chính thức sang trạng thái {@link MeetingStatus#CONFIRMED} với khung giờ và liên kết ngoài
	 * đã xác định.
	 */
	public void confirm(Long confirmedSlotId, String externalLink, Instant now) {
		this.status = MeetingStatus.CONFIRMED;
		this.confirmedSlotId = confirmedSlotId;
		this.externalLink = externalLink;
		this.updatedAt = now.truncatedTo(ChronoUnit.SECONDS);
	}

	public Long getId() {
		return this.id;
	}

	public Long getGroupId() {
		return this.groupId;
	}

	public Long getCreatorId() {
		return this.creatorId;
	}

	public String getTitle() {
		return this.title;
	}

	public String getDescription() {
		return this.description;
	}

	public String getExternalLink() {
		return this.externalLink;
	}

	public MeetingStatus getStatus() {
		return this.status;
	}

	public Long getConfirmedSlotId() {
		return this.confirmedSlotId;
	}

	public Instant getCreatedAt() {
		return this.createdAt;
	}

	public Instant getUpdatedAt() {
		return this.updatedAt;
	}

}
