package com.teamwork.backend.group;

import java.util.List;

import com.teamwork.backend.auth.CurrentUserId;
import com.teamwork.backend.group.dto.CreateInvitationRequest;
import com.teamwork.backend.group.dto.GroupInvitationResponse;
import com.teamwork.backend.group.dto.GroupResponse;
import com.teamwork.backend.group.dto.ReceivedInvitationResponse;
import com.teamwork.backend.group.dto.SentInvitationResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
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
@Tag(name = "Lời mời")
@RestController
public class InvitationController {

	private final InvitationService invitationService;

	public InvitationController(InvitationService invitationService) {
		this.invitationService = invitationService;
	}

	@PostMapping("/api/groups/{groupId}/invitations")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Mời người dùng vào nhóm",
			description = "Chỉ Trưởng nhóm. Email người được mời phải thuộc một tài khoản đã đăng ký. "
					+ "Response trả hạn xác nhận qua expiresAt.")
	@ApiResponse(responseCode = "400",
			description = "BAD_REQUEST nếu groupId hoặc JSON sai; VALIDATION_ERROR nếu email không hợp lệ hoặc chưa đăng ký.")
	@ApiResponse(responseCode = "403", description = "FORBIDDEN — người gọi không phải Trưởng nhóm.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — nhóm không tồn tại hoặc người gọi không thuộc nhóm.")
	@ApiResponse(responseCode = "409",
			description = "ALREADY_MEMBER nếu đã là thành viên; INVITATION_ALREADY_PENDING nếu đã có lời mời đang chờ.")
	public SentInvitationResponse invite(@CurrentUserId Long userId, @PathVariable Long groupId,
			@Valid @RequestBody CreateInvitationRequest request) {
		return this.invitationService.invite(groupId, userId, request);
	}

	@GetMapping("/api/groups/{groupId}/invitations")
	@Operation(summary = "Xem lời mời đang chờ của nhóm",
			description = "Chỉ Trưởng nhóm. Trả danh sách lời mời đang chờ và còn hạn, mới nhất trước.")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "BAD_REQUEST — groupId không phải số nguyên.")
	@ApiResponse(responseCode = "403", description = "FORBIDDEN — người gọi không phải Trưởng nhóm.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — nhóm không tồn tại hoặc người gọi không thuộc nhóm.")
	public List<GroupInvitationResponse> groupInvitations(@CurrentUserId Long userId, @PathVariable Long groupId) {
		return this.invitationService.getGroupInvitations(groupId, userId);
	}

	@PostMapping("/api/groups/{groupId}/invitations/{invitationId}/revoke")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Thu hồi lời mời đang chờ",
			description = "Chỉ Trưởng nhóm. Sau khi thu hồi, người được mời không còn thấy lời mời trong danh sách.")
	@ApiResponse(responseCode = "204", description = "Đã thu hồi lời mời")
	@ApiResponse(responseCode = "400", description = "BAD_REQUEST — groupId hoặc invitationId không phải số nguyên.")
	@ApiResponse(responseCode = "403", description = "FORBIDDEN — người gọi không phải Trưởng nhóm.")
	@ApiResponse(responseCode = "404",
			description = "NOT_FOUND — không tìm thấy nhóm hoặc lời mời, hoặc người gọi không thuộc nhóm.")
	@ApiResponse(responseCode = "409",
			description = "INVITATION_EXPIRED nếu đã hết hạn. INVITATION_NOT_PENDING nếu đã chấp nhận, từ chối hoặc thu hồi.")
	public void revoke(@CurrentUserId Long userId, @PathVariable Long groupId, @PathVariable Long invitationId) {
		this.invitationService.revoke(groupId, invitationId, userId);
	}

	@GetMapping("/api/invitations")
	@Operation(summary = "Xem lời mời đang chờ của tôi",
			description = "Trả các lời mời đang chờ và còn hạn, kèm expiresAt.")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "401", description = "UNAUTHORIZED — thiếu JWT, JWT sai, hết hạn hoặc tài khoản không còn tồn tại.")
	public List<ReceivedInvitationResponse> myInvitations(@CurrentUserId Long userId) {
		return this.invitationService.getMyInvitations(userId);
	}

	@PostMapping("/api/invitations/{invitationId}/accept")
	@Operation(summary = "Chấp nhận lời mời")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "BAD_REQUEST — invitationId không phải số nguyên.")
	@ApiResponse(responseCode = "401", description = "UNAUTHORIZED — thiếu JWT, JWT sai, hết hạn hoặc tài khoản không còn tồn tại.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — lời mời không tồn tại hoặc không gửi tới người gọi.")
	@ApiResponse(responseCode = "409",
			description = "INVITATION_EXPIRED nếu đã hết hạn. INVITATION_NOT_PENDING nếu đã chấp nhận, từ chối hoặc thu hồi. "
					+ "ALREADY_MEMBER nếu người gọi đã thuộc nhóm.")
	public GroupResponse accept(@CurrentUserId Long userId, @PathVariable Long invitationId) {
		return this.invitationService.accept(invitationId, userId);
	}

	@PostMapping("/api/invitations/{invitationId}/decline")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Từ chối lời mời")
	@ApiResponse(responseCode = "400", description = "BAD_REQUEST — invitationId không phải số nguyên.")
	@ApiResponse(responseCode = "401", description = "UNAUTHORIZED — thiếu JWT, JWT sai, hết hạn hoặc tài khoản không còn tồn tại.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — lời mời không tồn tại hoặc không gửi tới người gọi.")
	@ApiResponse(responseCode = "409",
			description = "INVITATION_EXPIRED nếu đã hết hạn. INVITATION_NOT_PENDING nếu đã chấp nhận, từ chối hoặc thu hồi.")
	public void decline(@CurrentUserId Long userId, @PathVariable Long invitationId) {
		this.invitationService.decline(invitationId, userId);
	}

}
