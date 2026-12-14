package com.teamwork.backend.dashboard.dto;

import java.time.LocalDate;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.teamwork.backend.task.TaskStatus;

/**
 * Thông tin một nhiệm vụ được giao trên Dashboard cá nhân (#32), theo {@code docs/api/dashboard.md}.
 */
public record DashboardTaskResponse(
		Long id,
		Long groupId,
		String groupName,
		String title,
		String description,
		@JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
		LocalDate dueDate,
		TaskStatus status,
		@JsonProperty("isOverdue")
		boolean isOverdue) {

}
