package com.teamwork.backend.group;

import java.util.List;

import com.teamwork.backend.auth.CurrentUserId;
import com.teamwork.backend.group.dto.ChangeMemberRoleRequest;
import com.teamwork.backend.group.dto.GroupMemberResponse;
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
@RestController
@RequestMapping("/api/groups/{groupId}/members")
public class GroupMemberController {

	private final GroupMemberService groupMemberService;

	public GroupMemberController(GroupMemberService groupMemberService) {
		this.groupMemberService = groupMemberService;
	}

	@GetMapping
	public List<GroupMemberResponse> list(@CurrentUserId Long userId, @PathVariable Long groupId) {
		return this.groupMemberService.getMembers(groupId, userId);
	}

	/** {@code userId} trên đường dẫn là người bị loại, không phải người gọi. */
	@DeleteMapping("/{userId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void remove(@CurrentUserId Long currentUserId, @PathVariable Long groupId,
			@PathVariable("userId") Long memberUserId) {
		this.groupMemberService.removeMember(groupId, memberUserId, currentUserId);
	}

	/**
	 * {@code userId} trên đường dẫn là người được đổi vai trò, không phải người gọi. Trả danh sách thành viên sau khi
	 * đổi, vì chuyển quyền Trưởng nhóm làm đổi hai dòng cùng lúc.
	 */
	@PatchMapping("/{userId}")
	public List<GroupMemberResponse> changeRole(@CurrentUserId Long currentUserId, @PathVariable Long groupId,
			@PathVariable("userId") Long memberUserId, @Valid @RequestBody ChangeMemberRoleRequest request) {
		return this.groupMemberService.changeRole(groupId, memberUserId, request.toGroupRole(), currentUserId);
	}

}
