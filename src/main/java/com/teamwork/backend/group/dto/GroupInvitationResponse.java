package com.teamwork.backend.group.dto;

import java.time.Instant;

import com.teamwork.backend.group.GroupRole;
import com.teamwork.backend.group.Invitation;
import com.teamwork.backend.group.dto.ReceivedInvitationResponse.InviterSummary;
import com.teamwork.backend.user.User;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Một lời mời đang chờ của nhóm, nhìn từ phía Trưởng nhóm, theo mục 15 của {@code docs/api/groups.md} (#35). Có
 * {@code id} để Trưởng nhóm thu hồi lời mời.
 */
public record GroupInvitationResponse(Long id, String inviteeEmail,
		@Schema(implementation = String.class, allowableValues = "MEMBER") GroupRole role, InviterSummary inviter,
		Instant sentAt, Instant expiresAt) {

	/** {@code invitation} phải đã được tải kèm người gửi. */
	public static GroupInvitationResponse from(Invitation invitation) {
		User inviter = invitation.getInviter();
		return new GroupInvitationResponse(invitation.getId(), invitation.getInviteeEmail(), invitation.getRole(),
				new InviterSummary(inviter.getId(), inviter.getFullName()), invitation.getCreatedAt(),
				invitation.getExpiresAt());
	}

}
