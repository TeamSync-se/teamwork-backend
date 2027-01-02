package com.teamwork.backend.task;

import com.teamwork.backend.auth.CurrentUserId;
import com.teamwork.backend.common.page.PageResponse;
import com.teamwork.backend.task.dto.CreateTaskRequest;
import com.teamwork.backend.task.dto.ReassignTaskRequest;
import com.teamwork.backend.task.dto.TaskDetailResponse;
import com.teamwork.backend.task.dto.TaskSummaryResponse;
import com.teamwork.backend.task.dto.UpdateTaskRequest;
import com.teamwork.backend.task.dto.UpdateTaskStatusRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * API xem, tạo, sửa, phân công lại và cập nhật trạng thái nhiệm vụ trong nhóm làm việc, theo mục 3, 4, 5, 6, 7 và 8
 * của {@code docs/api/tasks.md}.
 */
@Tag(name = "Nhiệm vụ")
@RestController
@RequestMapping("/api/groups/{groupId}/tasks")
public class TaskController {

	private final TaskService taskService;

	public TaskController(TaskService taskService) {
		this.taskService = taskService;
	}

	@GetMapping
	@Operation(summary = "Xem danh sách nhiệm vụ của nhóm",
			description = "Kết hợp các bộ lọc; q tìm trong tên, bỏ khoảng trắng hai đầu, không phân biệt hoa thường và bỏ qua nếu rỗng. Sắp xếp theo hạn chót rồi id tăng dần.")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400",
			description = "BAD_REQUEST nếu status hoặc kiểu tham số sai; VALIDATION_ERROR nếu page/size ngoài khoảng"
					+ " hoặc q chứa ký tự NUL (%00).")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — nhóm không tồn tại hoặc người gọi không thuộc nhóm.")
	public PageResponse<TaskSummaryResponse> list(@CurrentUserId Long userId, @PathVariable Long groupId,
			@RequestParam(required = false) String q,
			@RequestParam(required = false) TaskStatus status,
			@RequestParam(required = false) Long assigneeId,
			@RequestParam(defaultValue = "0") @Min(value = 0, message = "Số trang không được nhỏ hơn 0") int page,
			@RequestParam(defaultValue = "20") @Min(value = 1, message = "Số nhiệm vụ mỗi trang phải từ 1 đến 100")
			@Max(value = 100, message = "Số nhiệm vụ mỗi trang phải từ 1 đến 100") int size) {
		return this.taskService.listTasks(groupId, userId, q, status, assigneeId, page, size);
	}

	@GetMapping("/{taskId}")
	@Operation(summary = "Xem chi tiết nhiệm vụ")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400", description = "BAD_REQUEST — groupId hoặc taskId không phải số nguyên.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — không tìm thấy nhóm/nhiệm vụ hoặc người gọi không thuộc nhóm.")
	public TaskDetailResponse get(@CurrentUserId Long userId, @PathVariable Long groupId, @PathVariable Long taskId) {
		return this.taskService.getTask(groupId, taskId, userId);
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Tạo nhiệm vụ",
			description = "Chỉ Trưởng nhóm. Nhiệm vụ có trạng thái TODO; người phụ trách phải là thành viên hiện tại của nhóm.")
	@ApiResponse(responseCode = "400",
			description = "BAD_REQUEST nếu ID, ngày hoặc JSON sai kiểu; VALIDATION_ERROR nếu tên, hạn chót hoặc người phụ trách sai"
					+ " quy tắc.")
	@ApiResponse(responseCode = "403", description = "FORBIDDEN — người gọi không phải Trưởng nhóm.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — nhóm không tồn tại hoặc người gọi không thuộc nhóm.")
	public TaskDetailResponse create(@CurrentUserId Long userId, @PathVariable Long groupId,
			@Valid @RequestBody CreateTaskRequest request) {
		return this.taskService.createTask(groupId, userId, request);
	}

	@PatchMapping("/{taskId}")
	@io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
			content = @Content(mediaType = "application/json", schema = @Schema(implementation = UpdateTaskRequest.class),
					examples = {
							@ExampleObject(name = "Xóa mô tả", value = "{\"description\":null}"),
							@ExampleObject(name = "Body rỗng bị từ chối", value = "{}"),
							@ExampleObject(name = "title null bị từ chối", value = "{\"title\":null}"),
							@ExampleObject(name = "dueDate null bị từ chối", value = "{\"dueDate\":null}") }))
	@Operation(summary = "Sửa thông tin nhiệm vụ",
			description = "Chỉ Trưởng nhóm. Gửi ít nhất một trong title, description, dueDate. Bỏ qua trường để giữ nguyên; description: null xóa mô tả, title và dueDate không nhận null.")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400",
			description = "BAD_REQUEST nếu ID, ngày hoặc kiểu JSON sai; VALIDATION_ERROR nếu không có trường hỗ trợ, title/dueDate là"
					+ " null hoặc dữ liệu sai quy tắc.")
	@ApiResponse(responseCode = "403", description = "FORBIDDEN — người gọi không phải Trưởng nhóm.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — không tìm thấy nhóm/nhiệm vụ hoặc người gọi không thuộc nhóm.")
	public TaskDetailResponse update(@CurrentUserId Long userId, @PathVariable Long groupId, @PathVariable Long taskId,
			@Valid @RequestBody UpdateTaskRequest request) {
		return this.taskService.updateTask(groupId, taskId, userId, request);
	}

	@PatchMapping("/{taskId}/assignee")
	@Operation(summary = "Đổi người phụ trách nhiệm vụ",
			description = "Chỉ Trưởng nhóm. Người phụ trách mới phải là thành viên hiện tại; gán trùng trả dữ liệu hiện tại.")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400",
			description = "BAD_REQUEST nếu ID hoặc JSON sai; VALIDATION_ERROR nếu assigneeId thiếu, null hoặc không phải thành viên.")
	@ApiResponse(responseCode = "403", description = "FORBIDDEN — người gọi không phải Trưởng nhóm.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — không tìm thấy nhóm/nhiệm vụ hoặc người gọi không thuộc nhóm.")
	public TaskDetailResponse reassign(@CurrentUserId Long userId, @PathVariable Long groupId, @PathVariable Long taskId,
			@Valid @RequestBody ReassignTaskRequest request) {
		return this.taskService.reassignTask(groupId, taskId, userId, request.assigneeId());
	}

	@PatchMapping("/{taskId}/status")
	@Operation(summary = "Cập nhật trạng thái nhiệm vụ",
			description = "Trưởng nhóm hoặc người phụ trách còn thuộc nhóm được cập nhật. Gửi trùng trạng thái trả dữ liệu hiện tại.")
	@ApiResponse(responseCode = "200", description = "Thành công", useReturnTypeSchema = true)
	@ApiResponse(responseCode = "400",
			description = "BAD_REQUEST nếu ID, kiểu trạng thái hoặc JSON sai; VALIDATION_ERROR nếu status thiếu hoặc ngoài tập cho phép.")
	@ApiResponse(responseCode = "403", description = "FORBIDDEN — người gọi không phải Trưởng nhóm hay người phụ trách.")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND — không tìm thấy nhóm/nhiệm vụ hoặc người gọi không thuộc nhóm.")
	public TaskDetailResponse updateStatus(@CurrentUserId Long userId, @PathVariable Long groupId,
			@PathVariable Long taskId, @Valid @RequestBody UpdateTaskStatusRequest request) {
		return this.taskService.updateTaskStatus(groupId, taskId, userId, request.toTaskStatus());
	}

}
