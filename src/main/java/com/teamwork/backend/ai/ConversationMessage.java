package com.teamwork.backend.ai;

import java.time.Instant;

/**
 * Một tin nhắn đưa vào bản tóm tắt, không phụ thuộc nguồn (tin nhắn nhóm #16, sau này phản hồi thread #24), để
 * {@link AiSummarizer} chỉ cần biết người gửi, nội dung và thời điểm.
 *
 * @param senderName họ tên người gửi
 * @param content nội dung văn bản thuần
 * @param sentAt thời điểm gửi
 */
record ConversationMessage(String senderName, String content, Instant sentAt) {
}
