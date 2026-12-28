package com.teamwork.backend.group.dto;

import java.time.Instant;

import com.teamwork.backend.group.Invitation;
import com.teamwork.backend.group.InvitationStatus;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Lời mời vừa gửi, nhìn từ phía Trưởng nhóm, theo mục 7 của {@code docs/api/groups.md}. Cố ý không có họ tên người
 * được mời, để API gửi lời mời không dùng được để tra họ tên của chủ một email.
 */
public record SentInvitationResponse(Long id, Long groupId, String inviteeEmail,
		@Schema(implementation = String.class, allowableValues = "PENDING") InvitationStatus status,
		Instant sentAt, Instant expiresAt) {

	public static SentInvitationResponse from(Invitation invitation) {
		return new SentInvitationResponse(invitation.getId(), invitation.getGroup().getId(),
				invitation.getInviteeEmail(), invitation.getStatus(), invitation.getCreatedAt(),
				invitation.getExpiresAt());
	}

}
