package com.teamwork.backend.group;

import java.util.List;

import com.teamwork.backend.auth.CurrentUserId;
import com.teamwork.backend.group.dto.CreateGroupRequest;
import com.teamwork.backend.group.dto.GroupResponse;
import com.teamwork.backend.group.dto.UpdateGroupRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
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
@Tag(name = "Nhóm và thành viên")
@RestController
@RequestMapping("/api/groups")
public class GroupController {

	private final GroupService groupService;

	public GroupController(GroupService groupService) {
		this.groupService = groupService;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Tạo nhóm",
			description = "Người tạo trở thành Trưởng nhóm.")
	@ApiResponse(responseCode = "400", description = "BAD_REQUEST nếu JSON sai; VALIDATION_ERROR nếu tên trống hoặc tên/mô tả quá dài.")
	@ApiResponse(responseCode = "401", description = "UNAUTHORIZED — thiếu JWT, JWT sai, hết hạn hoặc tài khoản không còn tồn tại.")
	public GroupResponse create(@CurrentUserId Long userId, @Valid @RequestBody CreateGroupRequest request) {
		return this.groupService.createGroup(userId, request);
	}

	@GetMapping
	@Operation(summary = "Xem các nhóm của tôi")
	public List<GroupResponse> list(@CurrentUserId Long userId) {
		return this.groupService.getMyGroups(userId);
	}

	@GetMapping("/{groupId}")
	@Operation(summary = "Xem chi tiết nhóm")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "BAD_REQUEST — groupId không phải số nguyên.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — nhóm không tồn tại hoặc người gọi không thuộc nhóm.")
	public GroupResponse get(@CurrentUserId Long userId, @PathVariable Long groupId) {
		return this.groupService.getGroup(userId, groupId);
	}

	@PatchMapping("/{groupId}")
	@io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
			content = @Content(mediaType = "application/json", schema = @Schema(implementation = UpdateGroupRequest.class),
					examples = {
							@ExampleObject(name = "Xóa mô tả", value = "{\"description\":null}"),
							@ExampleObject(name = "Body rỗng bị từ chối", value = "{}"),
							@ExampleObject(name = "name null bị từ chối", value = "{\"name\":null}") }))
	@Operation(summary = "Sửa thông tin nhóm",
			description = "Chỉ Trưởng nhóm. Gửi ít nhất một trong name, description. Bỏ qua trường để giữ nguyên; description: null xóa mô tả, name: null bị từ chối.")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400",
			description = "BAD_REQUEST nếu JSON, groupId hoặc kiểu trường sai; VALIDATION_ERROR nếu không gửi trường hỗ trợ hoặc"
					+ " tên/mô tả vi phạm giới hạn.")
	@ApiResponse(responseCode = "403", description = "FORBIDDEN — người gọi không phải Trưởng nhóm.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — nhóm không tồn tại hoặc người gọi không thuộc nhóm.")
	public GroupResponse update(@CurrentUserId Long userId, @PathVariable Long groupId,
			@Valid @RequestBody UpdateGroupRequest request) {
		return this.groupService.updateGroup(userId, groupId, request);
	}

}
