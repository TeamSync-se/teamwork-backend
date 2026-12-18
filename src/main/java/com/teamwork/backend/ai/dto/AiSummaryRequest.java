package com.teamwork.backend.ai.dto;

import java.time.OffsetDateTime;

import com.teamwork.backend.ai.SummarySourceType;
import com.teamwork.backend.common.json.IsoOffsetDateTimeDeserializer;
import com.teamwork.backend.thread.ThreadTargetType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Yêu cầu tóm tắt một đoạn trao đổi (#25, #84), theo mục 2 của {@code docs/api/ai.md}: chọn nguồn và phạm vi tin
 * nhắn (UC09 bước 1). Backend chỉ nhận phạm vi, không nhận nội dung văn bản hay người gửi từ frontend.
 *
 * @param sourceType nguồn trao đổi cần tóm tắt
 * @param targetType loại đối tượng gắn thread; bắt buộc với {@code THREAD}, với {@code GROUP_CHAT} phải để trống
 * @param targetId id đối tượng gắn thread, lớn hơn 0; bắt buộc với {@code THREAD}, với {@code GROUP_CHAT} phải để
 * trống
 * @param limit số tin nhắn gần nhất tối đa trong phạm vi, từ 1 đến 100; {@code null} nghĩa là
 * {@value #DEFAULT_LIMIT}
 * @param from chỉ lấy tin nhắn gửi từ thời điểm này (tính cả thời điểm này); {@code null} là không giới hạn
 * @param to chỉ lấy tin nhắn gửi đến thời điểm này (tính cả thời điểm này); {@code null} là không giới hạn
 */
@ValidAiSummaryRequest
public record AiSummaryRequest(
		@NotNull(message = "Nguồn tóm tắt không được để trống")
		SummarySourceType sourceType,
		ThreadTargetType targetType,
		Long targetId,
		@Min(value = 1, message = "Số tin nhắn tóm tắt phải từ 1 đến 100")
		@Max(value = 100, message = "Số tin nhắn tóm tắt phải từ 1 đến 100")
		Integer limit,
		@JsonDeserialize(using = IsoOffsetDateTimeDeserializer.class)
		OffsetDateTime from,
		@JsonDeserialize(using = IsoOffsetDateTimeDeserializer.class)
		OffsetDateTime to) {

	public static final int DEFAULT_LIMIT = 50;

	/** {@code limit} đã gửi, hoặc {@value #DEFAULT_LIMIT} khi không gửi. */
	public int limitOrDefault() {
		return (this.limit != null) ? this.limit : DEFAULT_LIMIT;
	}

}
