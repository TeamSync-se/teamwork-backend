package com.teamwork.backend.ai.dto;

import java.time.Instant;

import io.swagger.v3.oas.annotations.media.Schema;
import com.teamwork.backend.ai.SummarySourceType;
import com.teamwork.backend.thread.ThreadTargetType;

/**
 * Bản tóm tắt trả về (mục 3 của {@code docs/api/ai.md}). Không lưu vào CSDL (PA03 mục 4.2).
 *
 * @param summary nội dung tóm tắt bằng tiếng Việt, văn bản thuần, không rỗng
 * @param disclaimer lưu ý cố định rằng nội dung AI chỉ mang tính tham khảo (QĐ09)
 * @param sourceType nguồn đã tóm tắt
 * @param targetType loại đối tượng gắn thread đã gửi với {@code THREAD}; luôn {@code null} với {@code GROUP_CHAT}
 * @param targetId id đối tượng gắn thread đã gửi với {@code THREAD}; luôn {@code null} với {@code GROUP_CHAT}
 * @param messageCount số tin nhắn đã đưa vào tóm tắt
 * @param fromMessageAt thời điểm gửi của tin nhắn cũ nhất đã đưa vào
 * @param toMessageAt thời điểm gửi của tin nhắn mới nhất đã đưa vào
 * @param generatedAt thời điểm backend nhận được bản tóm tắt
 */
public record AiSummaryResponse(String summary, String disclaimer, SummarySourceType sourceType,
		@Schema(nullable = true) ThreadTargetType targetType,
		@Schema(types = { "integer", "null" }, format = "int64") Long targetId, int messageCount, Instant fromMessageAt, Instant toMessageAt, Instant generatedAt) {
}
