# Kiểm tra quyền theo nhóm

Mọi API dưới `/api/groups/{groupId}/...` kiểm tra quyền bằng `GroupAccessService` (package `common.access`, issue #12). Không tự viết lại truy vấn kiểm tra thành viên. Cần một kiểu kiểm tra mới thì thêm vào `GroupAccessService`, kèm test.

Mã lỗi theo mục 6 của [api/conventions.md](api/conventions.md): người ngoài nhóm nhận `404 NOT_FOUND` như thể nhóm không tồn tại; người trong nhóm nhưng thiếu quyền nhận `403 FORBIDDEN`.

## 1. Quy tắc

1. Controller lấy id người gọi bằng `@CurrentUserId` rồi truyền xuống service. Không nhận id người gọi hay vai trò từ body, query hoặc header khác.
2. Service gọi `GroupAccessService` **ở dòng đầu tiên**, trước khi đọc hay ghi dữ liệu của nhóm.
3. Dữ liệu con của nhóm (nhiệm vụ, cuộc họp, tài nguyên...) luôn tìm theo **cả id của nó lẫn `groupId`**. Không thấy thì trả `404`. Nếu chỉ tìm theo id, thành viên nhóm A sẽ đọc được dữ liệu của nhóm B qua đường dẫn `/api/groups/A/tasks/{id của nhóm B}`.

Làm đúng ba quy tắc trên thì thứ tự kiểm tra tự khớp với hợp đồng API: `401` (Spring Security) → `400` (`@Valid`, tham số đường dẫn) → `404` (không thuộc nhóm) → `403` (thiếu vai trò) → lỗi nghiệp vụ riêng của phân hệ.

## 2. Các hàm

| Hàm | Dùng khi | Lỗi |
|---|---|---|
| `requireMember(groupId, userId)` | Thao tác mọi thành viên đều làm được | `404` nếu nhóm không tồn tại hoặc người gọi không thuộc nhóm |
| `requireRole(groupId, userId, GroupRole.LEADER)` | Thao tác chỉ dành cho Trưởng nhóm | `404` như trên (kiểm tra trước), rồi `403` nếu không phải Trưởng nhóm |
| `filterMemberIds(groupId, userIds)` | Kiểm tra danh sách id frontend gửi lên (người được mời, người được giao việc) | Không ném lỗi; trả tập id là thành viên hiện tại |
| `isMember(groupId, userId)` | Chỉ dùng cho kênh realtime (kiểm tra lại quyền trước khi đẩy tin) | Không ném lỗi; trả `boolean`, API REST vẫn dùng `requireMember` |

`requireMember` và `requireRole` trả về `GroupMembership(groupId, userId, role)`, có hàm `isLeader()`.

## 3. Mẫu dùng

Mọi thành viên:

```java
@Transactional(readOnly = true)
public TaskResponse getTask(Long groupId, Long taskId, Long userId) {
	this.groupAccessService.requireMember(groupId, userId);
	Task task = this.taskRepository.findByIdAndGroupId(taskId, groupId)
		.orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND, "Không tìm thấy nhiệm vụ"));
	...
}
```

Chỉ Trưởng nhóm:

```java
this.groupAccessService.requireRole(groupId, userId, GroupRole.LEADER);
```

Người tạo **hoặc** Trưởng nhóm (tương tự cho người phụ trách hoặc Trưởng nhóm):

```java
GroupMembership membership = this.groupAccessService.requireMember(groupId, userId);
Meeting meeting = this.meetingRepository.findByIdAndGroupId(meetingId, groupId)
	.orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND, "Không tìm thấy cuộc họp"));
if (!membership.isLeader() && !meeting.getCreatorId().equals(userId)) {
	throw new BusinessException(CommonErrorCode.FORBIDDEN, "Chỉ người tạo cuộc họp hoặc Trưởng nhóm được chốt lịch");
}
```

Danh sách id gửi lên phải đều là thành viên:

```java
Set<Long> invitedIds = new LinkedHashSet<>(request.invitedUserIds());
if (this.groupAccessService.filterMemberIds(groupId, invitedIds).size() < invitedIds.size()) {
	throw new BusinessException(MeetingErrorCode.INVALID_PARTICIPANT);
}
```

## 4. Test bắt buộc

Acceptance Criteria của mọi issue có API theo nhóm phải có tiêu chí "người ngoài nhóm bị chặn" (mẫu issue và mục 2 của [review-checklist.md](review-checklist.md)). Với mỗi API theo nhóm, viết test cho:

- Người không thuộc nhóm nhận `404 NOT_FOUND`.
- Thành viên nhóm A gọi API với `groupId` của nhóm B nhận `404`.
- Thao tác chỉ dành cho Trưởng nhóm: thành viên thường nhận `403 FORBIDDEN`.

Tạo nhóm và thành viên thật trong test bằng `WorkGroupRepository` và `GroupMemberRepository`. Khi dọn dữ liệu, xóa theo thứ tự: bảng của phân hệ → `group_members` → `work_groups` → `users`. Mẫu đầy đủ ở `GroupAccessHttpTests` và `GroupAccessServiceTests`.
