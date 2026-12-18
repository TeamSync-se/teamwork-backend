package com.teamwork.backend.thread;

import java.time.Instant;

import com.teamwork.backend.thread.dto.ThreadMessageResponse;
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
import jakarta.persistence.Table;
import org.hibernate.annotations.Generated;

@Entity
@Table(name = "thread_messages")
public class ThreadMessage {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "group_id", nullable = false)
	private Long groupId;

	@Enumerated(EnumType.STRING)
	@Column(name = "target_type", nullable = false, length = 20)
	private ThreadTargetType targetType;

	@Column(name = "target_id", nullable = false)
	private Long targetId;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "sender_id")
	private User sender;

	@Column(nullable = false)
	private String content;

	@Generated
	@Column(name = "created_at", nullable = false, insertable = false, updatable = false)
	private Instant createdAt;

	protected ThreadMessage() {
	}

	ThreadMessage(Long groupId, ThreadTargetType targetType, Long targetId, User sender, String content) {
		this.groupId = groupId;
		this.targetType = targetType;
		this.targetId = targetId;
		this.sender = sender;
		this.content = content;
	}

	ThreadMessageResponse toResponse() {
		return new ThreadMessageResponse(this.id, this.groupId, this.targetType, this.targetId, this.content,
				new ThreadMessageResponse.Sender(this.sender.getId(), this.sender.getFullName()), this.createdAt);
	}

}
