package com.teamwork.backend.group;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import com.teamwork.backend.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

/**
 * Một người thuộc một nhóm với một vai trò, ánh xạ bảng {@code group_members}. CSDL chặn một người xuất hiện hai
 * lần trong cùng một nhóm (ràng buộc {@code group_members_group_user_key}).
 */
@Entity
@Table(name = "group_members")
public class GroupMember {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "group_id", nullable = false, updatable = false)
	private WorkGroup group;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "user_id", nullable = false, updatable = false)
	private User user;

	@Enumerated(EnumType.STRING)
	@Column(name = "role", nullable = false, length = 20)
	private GroupRole role;

	/** Lưu giờ UTC trong cột {@code TIMESTAMP}, như {@code User.createdAt}. */
	@Column(name = "joined_at", nullable = false, updatable = false)
	private Instant joinedAt;

	protected GroupMember() {
	}

	public GroupMember(WorkGroup group, User user, GroupRole role) {
		this.group = group;
		this.user = user;
		this.role = role;
	}

	@PrePersist
	void onCreate() {
		this.joinedAt = Instant.now().truncatedTo(ChronoUnit.SECONDS);
	}

	public Long getId() {
		return this.id;
	}

	public WorkGroup getGroup() {
		return this.group;
	}

	public User getUser() {
		return this.user;
	}

	public GroupRole getRole() {
		return this.role;
	}

	public Instant getJoinedAt() {
		return this.joinedAt;
	}

}
