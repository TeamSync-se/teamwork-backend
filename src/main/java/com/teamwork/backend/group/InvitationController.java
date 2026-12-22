package com.teamwork.backend.group;

import java.util.List;

import com.teamwork.backend.auth.CurrentUserId;
import com.teamwork.backend.group.dto.CreateInvitationRequest;
import com.teamwork.backend.group.dto.GroupInvitationResponse;
import com.teamwork.backend.group.dto.GroupResponse;
import com.teamwork.backend.group.dto.ReceivedInvitationResponse;
import com.teamwork.backend.group.dto.SentInvitationResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * API lời mời vào nhóm, theo mục 7 đến 10, 15 và 16 của {@code docs/api/groups.md}. Cần đăng nhập.
 */
@RestController
public class InvitationController {

	private final InvitationService invitationService;

	public InvitationController(InvitationService invitationService) {
		this.invitationService = invitationService;
	}

	@PostMapping("/api/groups/{groupId}/invitations")
	@ResponseStatus(HttpStatus.CREATED)
	public SentInvitationResponse invite(@CurrentUserId Long userId, @PathVariable Long groupId,
			@Valid @RequestBody CreateInvitationRequest request) {
		return this.invitationService.invite(groupId, userId, request);
	}

	@GetMapping("/api/groups/{groupId}/invitations")
	public List<GroupInvitationResponse> groupInvitations(@CurrentUserId Long userId, @PathVariable Long groupId) {
		return this.invitationService.getGroupInvitations(groupId, userId);
	}

	@PostMapping("/api/groups/{groupId}/invitations/{invitationId}/revoke")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void revoke(@CurrentUserId Long userId, @PathVariable Long groupId, @PathVariable Long invitationId) {
		this.invitationService.revoke(groupId, invitationId, userId);
	}

	@GetMapping("/api/invitations")
	public List<ReceivedInvitationResponse> myInvitations(@CurrentUserId Long userId) {
		return this.invitationService.getMyInvitations(userId);
	}

	@PostMapping("/api/invitations/{invitationId}/accept")
	public GroupResponse accept(@CurrentUserId Long userId, @PathVariable Long invitationId) {
		return this.invitationService.accept(invitationId, userId);
	}

	@PostMapping("/api/invitations/{invitationId}/decline")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void decline(@CurrentUserId Long userId, @PathVariable Long invitationId) {
		this.invitationService.decline(invitationId, userId);
	}

}
