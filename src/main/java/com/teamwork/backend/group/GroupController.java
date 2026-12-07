package com.teamwork.backend.group;

import java.util.List;

import com.teamwork.backend.auth.CurrentUserId;
import com.teamwork.backend.group.dto.CreateGroupRequest;
import com.teamwork.backend.group.dto.GroupResponse;
import com.teamwork.backend.group.dto.UpdateGroupRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * API nhóm làm việc, theo {@code docs/api/groups.md}. Cần đăng nhập.
 */
@RestController
@RequestMapping("/api/groups")
public class GroupController {

	private final GroupService groupService;

	public GroupController(GroupService groupService) {
		this.groupService = groupService;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public GroupResponse create(@CurrentUserId Long userId, @Valid @RequestBody CreateGroupRequest request) {
		return this.groupService.createGroup(userId, request);
	}

	@GetMapping
	public List<GroupResponse> list(@CurrentUserId Long userId) {
		return this.groupService.getMyGroups(userId);
	}

	@GetMapping("/{groupId}")
	public GroupResponse get(@CurrentUserId Long userId, @PathVariable Long groupId) {
		return this.groupService.getGroup(userId, groupId);
	}

	@PatchMapping("/{groupId}")
	public GroupResponse update(@CurrentUserId Long userId, @PathVariable Long groupId,
			@Valid @RequestBody UpdateGroupRequest request) {
		return this.groupService.updateGroup(userId, groupId, request);
	}

}
