package com.teamwork.backend.ai;

import java.util.List;

/** Dịch vụ AI tạo bản tóm tắt. Không kiểm tra quyền và không kiểm tra độ dài: người gọi phải làm trước. */
interface AiSummarizer {

	/**
	 * Tóm tắt các tin nhắn đã xếp từ cũ đến mới.
	 *
	 * @return nội dung tóm tắt, không rỗng, đã bỏ khoảng trắng hai đầu
	 * @throws com.teamwork.backend.common.error.BusinessException mã {@code EXTERNAL_SERVICE_ERROR}: {@code 502} khi
	 * dịch vụ AI trả lỗi hoặc trả nội dung không dùng được, {@code 503} khi quá thời gian chờ hoặc không kết nối được
	 */
	String summarize(List<ConversationMessage> conversation);

}
