# Hợp đồng API: Dashboard tổng hợp hoạt động (F5)

> **Hiệu lực:** khi được merge vào `main`. Muốn thay đổi thì mở pull request theo mục 8 của [conventions.md](conventions.md).
> **Issue backend:** #32 Dashboard cá nhân.
> **Issue frontend:** `TeamSync-se/teamsync-frontend` #27.
> **Use Case:** UC16 (`FR-23`, `FR-24`). **Màn hình prototype:** 7.1, 7.2.
> Các quy ước chung (định dạng lỗi, cách gửi token, định dạng thời điểm, quyền theo nhóm) nằm ở [conventions.md](conventions.md).

| API | Mục đích | Issue BE | Cần đăng nhập |
|---|---|---|---|
| `GET /api/dashboard` | Lấy dữ liệu Dashboard cá nhân tổng hợp (`FR-23`) hoặc lọc theo một nhóm (`FR-24`) | #32 | Có |

## 1. Quy tắc chung của phân hệ Dashboard

- **Danh tính người gọi:** Luôn lấy từ JWT token (`Authorization: Bearer <accessToken>`). Không nhận `userId` hay vai trò từ tham số truy vấn hoặc body.
- **Chế độ tổng hợp (`FR-23`, màn hình 7.1):** Khi không truyền `groupId` (hoặc truyền chuỗi rỗng `?groupId=`), backend tổng hợp dữ liệu từ tất cả các nhóm mà người gọi hiện đang là thành viên (`group_members`).
  - **Kịch bản phụ 2a (chưa tham gia nhóm nào):** Trả `200 OK` với `selectedGroupId: null` và bốn danh sách rỗng (`groups`, `assignedTasks`, `upcomingDeadlines`, `upcomingMeetings` đều là `[]`).
- **Chế độ lọc theo nhóm (`FR-24`, màn hình 7.2):** Khi truyền `groupId`, backend kiểm tra quyền thành viên qua cơ chế dùng chung (`GroupAccessService.requireMember`) trước khi đọc dữ liệu.
  - Nếu nhóm không tồn tại hoặc người gọi không phải thành viên hiện tại của nhóm (bao gồm người vừa bị loại khỏi nhóm): trả `404 NOT_FOUND` với `detail`: `"Không tìm thấy nhóm"` theo mục 6 của [conventions.md](conventions.md).
  - Trường `groups` vẫn trả đầy đủ các nhóm mà người gọi đang tham gia để frontend giữ danh sách chọn trong bộ lọc chuyển nhóm (màn hình 7.2), trong khi `assignedTasks`, `upcomingDeadlines` và `upcomingMeetings` chỉ chứa dữ liệu thuộc `groupId` đã chọn.
- **Thu hồi quyền tức thì (`QĐ04`, `QĐ08`):** Mọi truy vấn `tasks` và `meetings` đều ràng buộc qua bảng `group_members` của người gọi. Khi người dùng rời hoặc bị loại khỏi nhóm (#14), dù dữ liệu lịch sử (`assignee_id`, `creator_id`, `meeting_participants`) vẫn giữ nguyên trong CSDL, dữ liệu của nhóm đó lập tức không còn xuất hiện trên Dashboard (cả chế độ tổng hợp lẫn lọc theo nhóm).
- **Nhiệm vụ được giao (`assignedTasks`):**
  - Lấy các nhiệm vụ có `assigneeId` bằng người gọi thuộc các nhóm hiện đang tham gia (và đúng `groupId` nếu đang lọc), ở trạng thái chưa hoàn thành (`"TODO"` hoặc `"IN_PROGRESS"`). Nhiệm vụ `"DONE"` không hiển thị trong danh sách cần làm trên Dashboard.
  - Sắp xếp ổn định theo `dueDate` tăng dần, sau đó `id` tăng dần.
  - `isOverdue = true` khi `dueDate < ngày hiện tại` theo múi giờ Việt Nam (`Asia/Ho_Chi_Minh`, dùng bean `Clock` chung). Nhiệm vụ có `dueDate` bằng đúng ngày hiện tại có `isOverdue = false`.
- **Sắp đến hạn (`upcomingDeadlines`):**
  - Tập con của `assignedTasks` (các nhiệm vụ được giao chưa hoàn thành) có `dueDate <= ngày hiện tại + 3 ngày` theo giờ Việt Nam (`Asia/Ho_Chi_Minh`), bao gồm cả nhiệm vụ đã quá hạn chưa hoàn thành và nhiệm vụ có hạn trong 3 ngày tới.
  - Giữ nguyên thứ tự sắp xếp `dueDate` tăng dần, sau đó `id` tăng dần.
- **Cuộc họp sắp tới (`upcomingMeetings`):**
  - Lấy các cuộc họp thuộc các nhóm hiện đang tham gia (và đúng `groupId` nếu đang lọc) mà người gọi là người tạo (`creator_id`) hoặc nằm trong danh sách mời (`meeting_participants`).
  - Bao gồm hai loại: cuộc họp đã chốt lịch còn hiệu lực (`status = "CONFIRMED"` và `confirmedEndTime > hiện tại` theo UTC qua bean `Clock`) và cuộc họp đang mở bình chọn (`status = "VOTING"`). Cuộc họp đã kết thúc (`confirmedEndTime <= hiện tại`) bị loại trừ.
  - Sắp xếp ổn định: các cuộc họp `"CONFIRMED"` đứng trước theo `confirmedStartTime` tăng dần, sau đó `id` tăng dần; tiếp theo là các cuộc họp `"VOTING"` theo thời điểm bắt đầu sớm nhất trong các khung giờ đề xuất tăng dần (`NULLS LAST`), `createdAt` tăng dần, rồi `id` tăng dần.
  - `hasMyVote` cho biết người gọi đã có ít nhất một phiếu bầu ở cuộc họp này hay chưa.
- **Định dạng dữ liệu và mã lỗi:** Trường không có giá trị trả `null`, không bỏ trường. Thời điểm là chuỗi ISO 8601 UTC có hậu tố `Z`; ngày là `"yyyy-MM-dd"`. Phân hệ Dashboard không định nghĩa mã lỗi riêng, chỉ dùng mã lỗi chung ở mục 5 của [conventions.md](conventions.md).

## 2. Lấy dữ liệu Dashboard cá nhân: `GET /api/dashboard`

**Issue:** BE #32 · FE #27 · **Use Case:** UC16 (`FR-23`, `FR-24`) · **Màn hình:** 7.1, 7.2

### Tham số truy vấn (Query)

| Tham số | Bắt buộc | Kiểu | Mặc định | Quy tắc |
|---|---|---|---|---|
| `groupId` | Không | Số nguyên (`number`) | `null` | Không truyền hoặc rỗng: chế độ tổng hợp mọi nhóm đang tham gia. Có giá trị: lọc theo đúng nhóm `groupId` (phải là thành viên hiện tại của nhóm) |

### Thành công: `200 OK`

Ví dụ response ở chế độ tổng hợp (`GET /api/dashboard`):

```json
{
  "selectedGroupId": null,
  "groups": [
    {
      "id": 1,
      "name": "Đồ án Công nghệ phần mềm",
      "myRole": "LEADER"
    },
    {
      "id": 2,
      "name": "Phát triển ứng dụng Web",
      "myRole": "MEMBER"
    }
  ],
  "assignedTasks": [
    {
      "id": 12,
      "groupId": 1,
      "groupName": "Đồ án Công nghệ phần mềm",
      "title": "Thiết kế giao diện đăng nhập",
      "description": "Module Tài khoản người dùng",
      "dueDate": "2026-11-10",
      "status": "IN_PROGRESS",
      "isOverdue": false
    },
    {
      "id": 18,
      "groupId": 2,
      "groupName": "Phát triển ứng dụng Web",
      "title": "Xây dựng RESTful API cho module Giỏ hàng",
      "description": null,
      "dueDate": "2026-11-11",
      "status": "IN_PROGRESS",
      "isOverdue": false
    }
  ],
  "upcomingDeadlines": [
    {
      "id": 12,
      "groupId": 1,
      "groupName": "Đồ án Công nghệ phần mềm",
      "title": "Thiết kế giao diện đăng nhập",
      "description": "Module Tài khoản người dùng",
      "dueDate": "2026-11-10",
      "status": "IN_PROGRESS",
      "isOverdue": false
    },
    {
      "id": 18,
      "groupId": 2,
      "groupName": "Phát triển ứng dụng Web",
      "title": "Xây dựng RESTful API cho module Giỏ hàng",
      "description": null,
      "dueDate": "2026-11-11",
      "status": "IN_PROGRESS",
      "isOverdue": false
    }
  ],
  "upcomingMeetings": [
    {
      "id": 10,
      "groupId": 1,
      "groupName": "Đồ án Công nghệ phần mềm",
      "title": "Họp kiểm tra tiến độ",
      "status": "CONFIRMED",
      "confirmedStartTime": "2026-11-10T07:00:00Z",
      "confirmedEndTime": "2026-11-10T08:00:00Z",
      "externalLink": "https://meet.google.com/cnpm-sync",
      "hasMyVote": true,
      "createdAt": "2026-11-08T03:00:00Z"
    },
    {
      "id": 15,
      "groupId": 2,
      "groupName": "Phát triển ứng dụng Web",
      "title": "Bình chọn giờ họp retro tuần 2",
      "status": "VOTING",
      "confirmedStartTime": null,
      "confirmedEndTime": null,
      "externalLink": null,
      "hasMyVote": false,
      "createdAt": "2026-11-09T09:00:00Z"
    }
  ]
}
```

Ví dụ response ở chế độ lọc theo nhóm (`GET /api/dashboard?groupId=1`):

```json
{
  "selectedGroupId": 1,
  "groups": [
    {
      "id": 1,
      "name": "Đồ án Công nghệ phần mềm",
      "myRole": "LEADER"
    },
    {
      "id": 2,
      "name": "Phát triển ứng dụng Web",
      "myRole": "MEMBER"
    }
  ],
  "assignedTasks": [
    {
      "id": 12,
      "groupId": 1,
      "groupName": "Đồ án Công nghệ phần mềm",
      "title": "Thiết kế giao diện đăng nhập",
      "description": "Module Tài khoản người dùng",
      "dueDate": "2026-11-10",
      "status": "IN_PROGRESS",
      "isOverdue": false
    }
  ],
  "upcomingDeadlines": [
    {
      "id": 12,
      "groupId": 1,
      "groupName": "Đồ án Công nghệ phần mềm",
      "title": "Thiết kế giao diện đăng nhập",
      "description": "Module Tài khoản người dùng",
      "dueDate": "2026-11-10",
      "status": "IN_PROGRESS",
      "isOverdue": false
    }
  ],
  "upcomingMeetings": [
    {
      "id": 10,
      "groupId": 1,
      "groupName": "Đồ án Công nghệ phần mềm",
      "title": "Họp kiểm tra tiến độ",
      "status": "CONFIRMED",
      "confirmedStartTime": "2026-11-10T07:00:00Z",
      "confirmedEndTime": "2026-11-10T08:00:00Z",
      "externalLink": "https://meet.google.com/cnpm-sync",
      "hasMyVote": true,
      "createdAt": "2026-11-08T03:00:00Z"
    }
  ]
}
```

| Trường | Kiểu | Mô tả |
|---|---|---|
| `selectedGroupId` | `number \| null` | ID nhóm đang lọc (`null` khi đang ở chế độ tổng hợp) |
| `groups` | `object[]` | Danh sách nhóm người gọi đang tham gia (nhóm tham gia gần nhất đứng đầu) |
| `groups[].id` | `number` | ID nhóm |
| `groups[].name` | `string` | Tên nhóm |
| `groups[].myRole` | `"LEADER" \| "MEMBER"` | Vai trò của người gọi trong nhóm |
| `assignedTasks` | `object[]` | Nhiệm vụ chưa hoàn thành được giao cho người gọi |
| `assignedTasks[].id` | `number` | ID nhiệm vụ |
| `assignedTasks[].groupId` | `number` | ID nhóm của nhiệm vụ |
| `assignedTasks[].groupName` | `string` | Tên nhóm của nhiệm vụ |
| `assignedTasks[].title` | `string` | Tên nhiệm vụ |
| `assignedTasks[].description` | `string \| null` | Mô tả ngắn của nhiệm vụ (`null` nếu không có) |
| `assignedTasks[].dueDate` | `string` | Hạn chót định dạng `"yyyy-MM-dd"` |
| `assignedTasks[].status` | `"TODO" \| "IN_PROGRESS"` | Trạng thái nhiệm vụ |
| `assignedTasks[].isOverdue` | `boolean` | `true` nếu `dueDate < hôm nay` theo giờ Việt Nam |
| `upcomingDeadlines` | `object[]` | Tập con của `assignedTasks` có `dueDate <= hôm nay + 3 ngày`, cùng cấu trúc phần tử với `assignedTasks[]` |
| `upcomingMeetings` | `object[]` | Cuộc họp đã chốt sắp tới hoặc đang bình chọn mà người gọi tạo hoặc được mời |
| `upcomingMeetings[].id` | `number` | ID cuộc họp |
| `upcomingMeetings[].groupId` | `number` | ID nhóm của cuộc họp |
| `upcomingMeetings[].groupName` | `string` | Tên nhóm của cuộc họp |
| `upcomingMeetings[].title` | `string` | Tiêu đề cuộc họp |
| `upcomingMeetings[].status` | `"VOTING" \| "CONFIRMED"` | Trạng thái cuộc họp |
| `upcomingMeetings[].confirmedStartTime` | `string \| null` | Thời điểm bắt đầu đã chốt, UTC (`null` nếu `VOTING`) |
| `upcomingMeetings[].confirmedEndTime` | `string \| null` | Thời điểm kết thúc đã chốt, UTC (`null` nếu `VOTING`) |
| `upcomingMeetings[].externalLink` | `string \| null` | Liên kết phòng họp trực tuyến (`null` nếu không có) |
| `upcomingMeetings[].hasMyVote` | `boolean` | Người gọi đã có ít nhất một phiếu bình chọn trong cuộc họp này hay chưa |
| `upcomingMeetings[].createdAt` | `string` | Thời điểm tạo cuộc họp (UTC) |

### Lỗi và thứ tự kiểm tra

Thứ tự kiểm tra: `401` → `400` → `404`.

| HTTP | `code` | Khi nào | Frontend hiển thị |
|---|---|---|---|
| `401` | `UNAUTHORIZED` | Thiếu token, token sai hoặc hết hạn | Xóa token, chuyển về `/login` |
| `400` | `BAD_REQUEST` | `groupId` không phải số nguyên hợp lệ | Hiện `detail` hoặc bỏ bộ lọc không hợp lệ |
| `404` | `NOT_FOUND` | Nhóm không tồn tại hoặc người gọi không thuộc nhóm `groupId` (`detail`: `"Không tìm thấy nhóm"`) | Hiện thông báo không tìm thấy nhóm kèm nút xóa bộ lọc về tổng hợp |

## 3. Luồng sử dụng phía frontend và phạm vi Milestone 1

### Luồng màn hình

1. **Dashboard cá nhân tổng hợp (màn hình 7.1 — `/dashboard`):**
   - Gọi `GET /api/dashboard`.
   - Nếu `groups.length === 0`: hiển thị trạng thái trống kèm nút dẫn tới `/groups` ("Tạo nhóm" / "Nhóm của tôi") và `/invitations` ("Xem lời mời"), theo kịch bản phụ 2a của UC16.
   - Đổ danh sách `groups` vào dropdown lọc nhóm (`"Tất cả nhóm"` + từng nhóm).
   - Hiển thị 3 khối dữ liệu: bảng **"Nhiệm vụ được giao"** (`assignedTasks`, link `"Chi tiết"` tới `/groups/[groupId]/tasks/[taskId]`), thẻ **"Sắp đến hạn"** (`upcomingDeadlines`, nhấn vào mở `/groups/[groupId]/tasks/[taskId]`), thẻ **"Cuộc họp sắp tới"** (`upcomingMeetings`, link `"Chi tiết"` / `"Bình chọn"` tới `/groups/[groupId]/meetings/[meetingId]`, nút `"Vào họp"` mở `externalLink` khi `externalLink !== null`).
2. **Dashboard lọc theo nhóm (màn hình 7.2 — `/dashboard?group=[groupId]`):**
   - Khi người dùng chọn một nhóm trong dropdown, gọi `GET /api/dashboard?groupId={groupId}`.
   - Khi bấm `"Xóa bộ lọc"` hoặc chọn `"Tất cả nhóm"`, gọi lại `GET /api/dashboard` không kèm `groupId`.
   - Nếu nhận `404 NOT_FOUND` (nhóm không hợp lệ hoặc vừa bị loại khỏi nhóm), hiển thị thông báo rõ ràng và cho phép quay về chế độ tổng hợp.

### Ngoài phạm vi Milestone 1 (không có trong hợp đồng này)

- Ô `"Tìm nhanh..."` trên đầu trang prototype 7.1 lọc ngay trên dữ liệu đã tải phía client, không gửi query tìm kiếm lên backend.
- Biểu tượng chuông thông báo ở thanh trên cùng sử dụng phân hệ thông báo (`#26`).
- Đồng bộ Dashboard theo thời gian thực qua WebSocket/STOMP (Milestone 1 dùng REST + nút làm mới).
- Bảng `tasks` trong PA03 không có cột riêng cho tên module; dòng phụ dưới tên nhiệm vụ hiển thị từ `description`.
