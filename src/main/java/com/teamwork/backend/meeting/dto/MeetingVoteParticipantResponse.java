package com.teamwork.backend.meeting.dto;

/**
 * Thông tin thành viên tham gia trong bảng tổng hợp bình chọn khung giờ họp (#29).
 */
public record MeetingVoteParticipantResponse(Long id, String fullName, boolean hasVoted) {

}
