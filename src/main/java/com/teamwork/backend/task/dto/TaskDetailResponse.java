package com.teamwork.backend.task.dto;

import java.time.Instant;
import java.time.LocalDate;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import com.teamwork.backend.task.TaskStatus;

/**
 * Chi tiết nhiệm vụ dùng chung cho các endpoint phân hệ F3, theo mục 2 của {@code docs/api/tasks.md}.
 */
public record TaskDetailResponse(
		Long id,
		Long groupId,
		String title,
		@Schema(types = { "string", "null" }) String description,
		TaskStatus status,
		@JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
		LocalDate dueDate,
		TaskUserSummaryResponse assignee,
		TaskUserSummaryResponse creator,
		@JsonFormat(shape = JsonFormat.Shape.STRING)
		Instant createdAt,
		@JsonFormat(shape = JsonFormat.Shape.STRING)
		Instant updatedAt) {

}
