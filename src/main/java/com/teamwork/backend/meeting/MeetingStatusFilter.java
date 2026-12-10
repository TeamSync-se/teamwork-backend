package com.teamwork.backend.meeting;

/**
 * Bộ lọc truy vấn danh sách cuộc họp theo trạng thái và thời điểm ({@code ?status=}), theo mục 4 của
 * {@code docs/api/meetings.md}.
 */
public enum MeetingStatusFilter {

	VOTING,
	CONFIRMED,
	UPCOMING,
	PAST,
	ALL

}
