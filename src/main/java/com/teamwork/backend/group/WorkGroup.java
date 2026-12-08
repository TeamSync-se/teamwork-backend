package com.teamwork.backend.group;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

/**
 * Nhóm làm việc, ánh xạ bảng {@code work_groups}. Lớp không đặt tên {@code Group} vì {@code GROUP} là từ khóa
 * của JPQL, giống lý do bảng không đặt tên {@code groups}.
 * <p>
 * Thành viên và vai trò nằm ở {@link GroupMember}.
 */
@Entity
@Table(name = "work_groups")
public class WorkGroup {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "name", nullable = false, length = 100)
	private String name;

	@Column(name = "description", length = 500)
	private String description;

	/** Lưu giờ UTC trong cột {@code TIMESTAMP}, như {@code User.createdAt}. */
	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	protected WorkGroup() {
	}

	public WorkGroup(String name, String description) {
		this.name = name;
		this.description = description;
	}

	/** Bỏ phần lẻ của giây, để thời điểm trả về ngay sau khi tạo giống hệt thời điểm đọc lại từ CSDL. */
	@PrePersist
	void onCreate() {
		this.createdAt = Instant.now().truncatedTo(ChronoUnit.SECONDS);
	}

	/**
	 * Đổi tên và mô tả nhóm (#15). Giá trị truyền vào đã được kiểm tra ở {@code UpdateGroupRequest}: tên không trống,
	 * mô tả {@code null} nghĩa là không có mô tả.
	 */
	public void updateInfo(String name, String description) {
		this.name = name;
		this.description = description;
	}

	public Long getId() {
		return this.id;
	}

	public String getName() {
		return this.name;
	}

	public String getDescription() {
		return this.description;
	}

	public Instant getCreatedAt() {
		return this.createdAt;
	}

}
