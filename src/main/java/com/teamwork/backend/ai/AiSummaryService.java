package com.teamwork.backend.ai;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

import com.teamwork.backend.ai.dto.AiSummaryRequest;
import com.teamwork.backend.ai.dto.AiSummaryResponse;
import com.teamwork.backend.common.error.BusinessException;
import com.teamwork.backend.message.MessageService;
import com.teamwork.backend.thread.ThreadMessageService;
import org.springframework.stereotype.Service;

/**
 * Tóm tắt một đoạn trao đổi của nhóm bằng AI (#25, #84, FR-11, UC09, QĐ09).
 * <p>
 * Chỉ đọc tin nhắn qua service của phân hệ nguồn (đã kiểm tra người gọi là thành viên nhóm, và với thread là đối tượng
 * gốc thuộc nhóm), nên AI chỉ nhận nội dung người yêu cầu được phép xem. Không lưu gì và không ghi CSDL. Lớp này cố ý
 * không mở giao dịch: việc đọc tin nhắn tự có giao dịch riêng, còn lời gọi AI có thể kéo dài tới {@code AI_TIMEOUT}
 * nên không được giữ kết nối CSDL.
 */
@Service
public class AiSummaryService {

	/** Lưu ý hiển thị kèm mọi bản tóm tắt (QĐ09, màn 3.3). */
	public static final String DISCLAIMER =
			"Nội dung AI chỉ mang tính tham khảo và cần đối chiếu với trao đổi gốc của các thành viên.";

	static final int MIN_MESSAGES = 2;

	static final int MIN_TOTAL_LENGTH = 50;

	private final MessageService messages;

	private final ThreadMessageService threadMessages;

	private final AiSummarizer summarizer;

	private final Clock clock;

	AiSummaryService(MessageService messages, ThreadMessageService threadMessages, AiSummarizer summarizer,
			Clock clock) {
		this.messages = messages;
		this.threadMessages = threadMessages;
		this.summarizer = summarizer;
		this.clock = clock;
	}

	/**
	 * Lấy tối đa {@code limit} tin nhắn gần nhất của nguồn trong {@code [from, to]}, kiểm tra đủ nội dung rồi mới gọi
	 * AI.
	 *
	 * @throws BusinessException {@code 404 NOT_FOUND} khi người gọi không thuộc nhóm, hoặc đối tượng gắn thread không
	 * tồn tại hay thuộc nhóm khác; {@code 400 INSUFFICIENT_CONTENT} khi phạm vi quá ngắn; {@code 502}/{@code 503
	 * EXTERNAL_SERVICE_ERROR} khi dịch vụ AI lỗi
	 */
	public AiSummaryResponse summarize(Long groupId, Long userId, AiSummaryRequest request) {
		List<ConversationMessage> conversation = switch (request.sourceType()) {
			case GROUP_CHAT -> readGroupChat(groupId, userId, request);
			case THREAD -> readThread(groupId, userId, request);
		};
		requireEnoughContent(conversation);
		String summary = this.summarizer.summarize(conversation);
		// Với GROUP_CHAT, validator đã bắt targetType và targetId phải null.
		return new AiSummaryResponse(summary, DISCLAIMER, request.sourceType(), request.targetType(),
				request.targetId(), conversation.size(), conversation.getFirst().sentAt(),
				conversation.getLast().sentAt(), Instant.now(this.clock));
	}

	private List<ConversationMessage> readGroupChat(Long groupId, Long userId, AiSummaryRequest request) {
		return this.messages
			.findRecent(groupId, userId, toInstant(request.from()), toInstant(request.to()), request.limitOrDefault())
			.stream()
			.map(message -> new ConversationMessage(message.sender().fullName(), message.content(),
					message.createdAt()))
			.toList();
	}

	private List<ConversationMessage> readThread(Long groupId, Long userId, AiSummaryRequest request) {
		return this.threadMessages
			.findRecent(groupId, userId, request.targetType(), request.targetId(), toInstant(request.from()),
					toInstant(request.to()), request.limitOrDefault())
			.stream()
			.map(message -> new ConversationMessage(message.sender().fullName(), message.content(),
					message.createdAt()))
			.toList();
	}

	/** UC09 kịch bản 2a: ít hơn 2 tin hoặc tổng độ dài dưới 50 ký tự thì từ chối, không gọi AI. */
	private static void requireEnoughContent(List<ConversationMessage> conversation) {
		int totalLength = conversation.stream().mapToInt(message -> message.content().strip().length()).sum();
		if (conversation.size() < MIN_MESSAGES || totalLength < MIN_TOTAL_LENGTH) {
			throw new BusinessException(AiErrorCode.INSUFFICIENT_CONTENT);
		}
	}

	private static Instant toInstant(OffsetDateTime value) {
		return (value != null) ? value.toInstant() : null;
	}

}
