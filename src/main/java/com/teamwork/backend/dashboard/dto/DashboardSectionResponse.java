package com.teamwork.backend.dashboard.dto;

import java.util.List;

/**
 * Một khối tóm tắt có giới hạn số mục hiển thị trên Dashboard kèm tổng số mục thỏa điều kiện (#32).
 *
 * @param items danh sách mục trả về cho khối (tối đa 5 mục)
 * @param totalItems tổng số mục thỏa điều kiện (kể cả phần không trả về)
 */
public record DashboardSectionResponse<T>(List<T> items, long totalItems) {

}
