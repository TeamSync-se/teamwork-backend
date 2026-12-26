package com.teamwork.backend.group;

/** Phát ra trong giao dịch đã lưu lời mời; {@code inviteeId} là id tài khoản của người được mời. */
public record InvitationCreatedEvent(Long invitationId, Long inviteeId) {
}
