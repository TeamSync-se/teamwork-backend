package com.teamwork.backend.task;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

/**
 * Thực thể nhiệm vụ trong một nhóm làm việc, ánh xạ bảng {@code tasks} (issue #20).
 * <p>
 * Thời điểm tạo và cập nhật được lưu với độ chính xác micro giây của PostgreSQL và trả về theo UTC.
 */
@Entity
@Table(name = "tasks")
public class Task {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "group_id", nullable = false, updatable = false)
	private Long groupId;

	@Column(name = "title", nullable = false, length = 255)
	private String title;

	@Column(name = "description", columnDefinition = "text")
	private String description;

	@Column(name = "due_date", nullable = false)
	private LocalDate dueDate;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 20)
	private TaskStatus status = TaskStatus.TODO;

	@Column(name = "assignee_id", nullable = false)
	private Long assigneeId;

	@Column(name = "creator_id", nullable = false, updatable = false)
	private Long creatorId;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected Task() {
	}

	public Task(Long groupId, String title, String description, LocalDate dueDate, Long assigneeId, Long creatorId,
			Instant now) {
		this.groupId = groupId;
		this.title = title;
		this.description = description;
		this.dueDate = dueDate;
		this.status = TaskStatus.TODO;
		this.assigneeId = assigneeId;
		this.creatorId = creatorId;
		Instant timestamp = now.truncatedTo(ChronoUnit.MICROS);
		this.createdAt = timestamp;
		this.updatedAt = timestamp;
	}

	@PrePersist
	void ensureTimestamps() {
		if (this.createdAt == null) {
			Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
			this.createdAt = now;
			if (this.updatedAt == null) {
				this.updatedAt = now;
			}
		}
	}

	/** Cập nhật thông tin mô tả công việc (không đổi người phụ trách hay trạng thái). */
	public void updateDetails(String title, String description, LocalDate dueDate, Instant now) {
		this.title = title;
		this.description = description;
		this.dueDate = dueDate;
		this.updatedAt = now.truncatedTo(ChronoUnit.MICROS);
	}

	void reassignTo(Long assigneeId, Instant now) {
		this.assigneeId = assigneeId;
		advanceUpdatedAt(now);
	}

	void changeStatus(TaskStatus status, Instant now) {
		this.status = status;
		advanceUpdatedAt(now);
	}

	private void advanceUpdatedAt(Instant now) {
		Instant timestamp = now.truncatedTo(ChronoUnit.MICROS);
		this.updatedAt = timestamp.isAfter(this.updatedAt) ? timestamp : this.updatedAt.plus(1, ChronoUnit.MICROS);
	}

	public Long getId() {
		return this.id;
	}

	public Long getGroupId() {
		return this.groupId;
	}

	public String getTitle() {
		return this.title;
	}

	public String getDescription() {
		return this.description;
	}

	public LocalDate getDueDate() {
		return this.dueDate;
	}

	public TaskStatus getStatus() {
		return this.status;
	}

	public Long getAssigneeId() {
		return this.assigneeId;
	}

	public Long getCreatorId() {
		return this.creatorId;
	}

	public Instant getCreatedAt() {
		return this.createdAt;
	}

	public Instant getUpdatedAt() {
		return this.updatedAt;
	}

}
