package com.teamwork.backend.dashboard.dto;

import java.time.LocalDate;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.teamwork.backend.task.TaskStatus;

/**
 * Thông tin một nhiệm vụ trên Dashboard cá nhân (#32), theo {@code docs/api/dashboard.md}.
 */
public record DashboardTaskResponse(
		Long id,
		String title,
		Long groupId,
		String groupName,
		TaskStatus status,
		@JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
		LocalDate dueDate) {

}
