package com.teamwork.backend.group;

import java.util.List;

import com.teamwork.backend.auth.CurrentUserId;
import com.teamwork.backend.group.dto.ChangeMemberRoleRequest;
import com.teamwork.backend.group.dto.GroupMemberResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * API xem danh sách, loại bỏ thành viên và đổi vai trò thành viên, theo mục 5, 6 và 12 của
 * {@code docs/api/groups.md}. Cần đăng nhập.
 */
@Tag(name = "Nhóm và thành viên")
@RestController
@RequestMapping("/api/groups/{groupId}/members")
public class GroupMemberController {

	private final GroupMemberService groupMemberService;

	public GroupMemberController(GroupMemberService groupMemberService) {
		this.groupMemberService = groupMemberService;
	}

	@GetMapping
	@Operation(summary = "Xem thành viên hiện tại của nhóm")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "BAD_REQUEST — groupId không phải số nguyên.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — nhóm không tồn tại hoặc người gọi không thuộc nhóm.")
	public List<GroupMemberResponse> list(@CurrentUserId Long userId, @PathVariable Long groupId) {
		return this.groupMemberService.getMembers(groupId, userId);
	}

	/** {@code userId} trên đường dẫn là người bị loại, không phải người gọi. */
	@DeleteMapping("/{userId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Loại thành viên khỏi nhóm",
			description = "Chỉ Trưởng nhóm, không thể loại chính Trưởng nhóm.")
	@ApiResponse(responseCode = "400", description = "BAD_REQUEST — groupId hoặc userId không phải số nguyên.")
	@ApiResponse(responseCode = "403", description = "FORBIDDEN — người gọi không phải Trưởng nhóm.")
	@ApiResponse(responseCode = "404",
			description = "NOT_FOUND — nhóm không tồn tại, người gọi không thuộc nhóm hoặc thành viên đích không tồn tại trong nhóm.")
	@ApiResponse(responseCode = "409", description = "CANNOT_REMOVE_LEADER — người bị loại là Trưởng nhóm.")
	public void remove(@CurrentUserId Long currentUserId, @PathVariable Long groupId,
			@PathVariable("userId") Long memberUserId) {
		this.groupMemberService.removeMember(groupId, memberUserId, currentUserId);
	}

	/**
	 * {@code userId} trên đường dẫn là người được đổi vai trò, không phải người gọi. Trả danh sách thành viên sau khi
	 * đổi, vì chuyển quyền Trưởng nhóm làm đổi hai dòng cùng lúc.
	 */
	@PatchMapping("/{userId}")
	@Operation(summary = "Đổi vai trò thành viên",
			description = "Chỉ Trưởng nhóm. Chuyển vai trò LEADER đồng thời hạ vai trò của người chuyển thành MEMBER.")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400",
			description = "BAD_REQUEST nếu ID hoặc JSON sai; VALIDATION_ERROR nếu role không phải LEADER hoặc MEMBER.")
	@ApiResponse(responseCode = "403", description = "FORBIDDEN — người gọi không phải Trưởng nhóm.")
	@ApiResponse(responseCode = "404",
			description = "NOT_FOUND — nhóm không tồn tại, người gọi không thuộc nhóm hoặc thành viên đích không tồn tại trong nhóm.")
	@ApiResponse(responseCode = "409", description = "CANNOT_DEMOTE_LEADER — không thể tự hạ vai trò Trưởng nhóm.")
	public List<GroupMemberResponse> changeRole(@CurrentUserId Long currentUserId, @PathVariable Long groupId,
			@PathVariable("userId") Long memberUserId, @Valid @RequestBody ChangeMemberRoleRequest request) {
		return this.groupMemberService.changeRole(groupId, memberUserId, request.toGroupRole(), currentUserId);
	}

}
