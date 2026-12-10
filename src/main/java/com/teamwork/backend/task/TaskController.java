package com.teamwork.backend.task;

import com.teamwork.backend.auth.CurrentUserId;
import com.teamwork.backend.common.page.PageResponse;
import com.teamwork.backend.task.dto.CreateTaskRequest;
import com.teamwork.backend.task.dto.ReassignTaskRequest;
import com.teamwork.backend.task.dto.TaskDetailResponse;
import com.teamwork.backend.task.dto.TaskSummaryResponse;
import com.teamwork.backend.task.dto.UpdateTaskRequest;
import com.teamwork.backend.task.dto.UpdateTaskStatusRequest;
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
@RestController
@RequestMapping("/api/groups/{groupId}/tasks")
public class TaskController {

	private final TaskService taskService;

	public TaskController(TaskService taskService) {
		this.taskService = taskService;
	}

	@GetMapping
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
	public TaskDetailResponse get(@CurrentUserId Long userId, @PathVariable Long groupId, @PathVariable Long taskId) {
		return this.taskService.getTask(groupId, taskId, userId);
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public TaskDetailResponse create(@CurrentUserId Long userId, @PathVariable Long groupId,
			@Valid @RequestBody CreateTaskRequest request) {
		return this.taskService.createTask(groupId, userId, request);
	}

	@PatchMapping("/{taskId}")
	public TaskDetailResponse update(@CurrentUserId Long userId, @PathVariable Long groupId, @PathVariable Long taskId,
			@Valid @RequestBody UpdateTaskRequest request) {
		return this.taskService.updateTask(groupId, taskId, userId, request);
	}

	@PatchMapping("/{taskId}/assignee")
	public TaskDetailResponse reassign(@CurrentUserId Long userId, @PathVariable Long groupId, @PathVariable Long taskId,
			@Valid @RequestBody ReassignTaskRequest request) {
		return this.taskService.reassignTask(groupId, taskId, userId, request.assigneeId());
	}

	@PatchMapping("/{taskId}/status")
	public TaskDetailResponse updateStatus(@CurrentUserId Long userId, @PathVariable Long groupId,
			@PathVariable Long taskId, @Valid @RequestBody UpdateTaskStatusRequest request) {
		return this.taskService.updateTaskStatus(groupId, taskId, userId, request.toTaskStatus());
	}

}
