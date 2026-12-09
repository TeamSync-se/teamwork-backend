package com.teamwork.backend.message;

import java.time.Instant;

import com.teamwork.backend.message.dto.MessageResponse;
import com.teamwork.backend.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.Generated;

@Entity
@Table(name = "messages")
public class Message {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "group_id", nullable = false)
	private Long groupId;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "sender_id")
	private User sender;

	@Column(nullable = false)
	private String content;

	@Generated
	@Column(name = "created_at", nullable = false, insertable = false, updatable = false)
	private Instant createdAt;

	protected Message() {
	}

	Message(Long groupId, User sender, String content) {
		this.groupId = groupId;
		this.sender = sender;
		this.content = content;
	}

	MessageResponse toResponse() {
		return new MessageResponse(this.id, this.groupId, this.content,
				new MessageResponse.Sender(this.sender.getId(), this.sender.getFullName()), this.createdAt);
	}

}
