package com.teamwork.backend.meeting.dto;

import java.util.List;

/**
 * Kết quả ghi nhận bình chọn khung giờ họp của người gọi (#28), theo mục 6 của {@code docs/api/meetings.md}.
 */
public record SubmitVotesResponse(Long meetingId, List<Long> selectedSlotIds) {

}
