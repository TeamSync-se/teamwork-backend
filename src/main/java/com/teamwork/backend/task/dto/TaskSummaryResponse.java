package com.teamwork.backend.task.dto;

import java.time.Instant;
import java.time.LocalDate;

import com.teamwork.backend.task.TaskStatus;

/**
 * Thông tin tóm tắt của một nhiệm vụ trong danh sách theo mục 4 của {@code docs/api/tasks.md} (#23).
 */
public record TaskSummaryResponse(Long id, String title, TaskStatus status, LocalDate dueDate,
		TaskUserSummaryResponse assignee, TaskUserSummaryResponse creator, Instant createdAt) {
}
