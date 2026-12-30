package com.teamwork.backend.task.dto;

import com.teamwork.backend.common.json.StrictJsonDeserializers;
import jakarta.validation.constraints.NotNull;
import tools.jackson.databind.annotation.JsonDeserialize;

/** Người phụ trách mới của nhiệm vụ theo mục 7 của hợp đồng API. */
public record ReassignTaskRequest(
		@JsonDeserialize(using = StrictJsonDeserializers.StrictLongDeserializer.class)
		@NotNull(message = "Người phụ trách không được để trống") Long assigneeId) {
}
