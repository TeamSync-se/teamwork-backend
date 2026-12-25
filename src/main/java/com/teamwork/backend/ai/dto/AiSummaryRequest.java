package com.teamwork.backend.ai.dto;

import java.time.OffsetDateTime;

import com.teamwork.backend.ai.SummarySourceType;
import com.teamwork.backend.common.json.IsoOffsetDateTimeDeserializer;
import com.teamwork.backend.thread.ThreadTargetType;
import io.swagger.v3.oas.annotations.media.Schema;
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
		@Schema(nullable = true, description = "Bắt buộc với THREAD; bỏ qua hoặc gửi null với GROUP_CHAT.")
		ThreadTargetType targetType,
		@Schema(types = { "integer", "null" }, minimum = "1",
				description = "Bắt buộc với THREAD; bỏ qua hoặc gửi null với GROUP_CHAT.")
		Long targetId,
		@Schema(types = { "integer", "null" }, defaultValue = "50")
		@Min(value = 1, message = "Số tin nhắn tóm tắt phải từ 1 đến 100")
		@Max(value = 100, message = "Số tin nhắn tóm tắt phải từ 1 đến 100")
		Integer limit,
		@Schema(types = { "string", "null" }, format = "date-time", description = "Mốc bắt đầu, bao gồm cả thời điểm này.")
		@JsonDeserialize(using = IsoOffsetDateTimeDeserializer.class)
		OffsetDateTime from,
		@Schema(types = { "string", "null" }, format = "date-time", description = "Mốc kết thúc, bao gồm cả thời điểm này. Không nhỏ hơn from.")
		@JsonDeserialize(using = IsoOffsetDateTimeDeserializer.class)
		OffsetDateTime to) {

	public static final int DEFAULT_LIMIT = 50;

	/** {@code limit} đã gửi, hoặc {@value #DEFAULT_LIMIT} khi không gửi. */
	public int limitOrDefault() {
		return (this.limit != null) ? this.limit : DEFAULT_LIMIT;
	}

}
