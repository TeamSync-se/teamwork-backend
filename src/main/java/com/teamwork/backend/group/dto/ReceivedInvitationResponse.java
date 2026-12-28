package com.teamwork.backend.group.dto;

import java.time.Instant;

import io.swagger.v3.oas.annotations.media.Schema;
import com.teamwork.backend.group.Invitation;
import com.teamwork.backend.group.WorkGroup;
import com.teamwork.backend.user.User;

/**
 * Một lời mời đang chờ, nhìn từ phía người được mời, theo mục 8 của {@code docs/api/groups.md} (màn hình 2.3).
 */
public record ReceivedInvitationResponse(Long id, GroupSummary group, InviterSummary inviter, Instant sentAt,
		Instant expiresAt) {

	/** {@code invitation} phải đã được tải kèm nhóm và người gửi. */
	public static ReceivedInvitationResponse from(Invitation invitation) {
		WorkGroup group = invitation.getGroup();
		User inviter = invitation.getInviter();
		return new ReceivedInvitationResponse(invitation.getId(),
				new GroupSummary(group.getId(), group.getName(), group.getDescription()),
				new InviterSummary(inviter.getId(), inviter.getFullName()), invitation.getCreatedAt(),
				invitation.getExpiresAt());
	}

	/** Nhóm được mời vào; {@code description} là {@code null} khi nhóm không có mô tả. */
	public record GroupSummary(Long id, String name, @Schema(types = { "string", "null" }) String description) {
	}

	/** Người gửi lời mời. */
	public record InviterSummary(Long id, String fullName) {
	}

}
