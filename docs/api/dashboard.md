# Hợp đồng API: Dashboard tổng hợp hoạt động (F5)

> **Hiệu lực:** khi được merge vào `main`. Muốn thay đổi thì mở pull request theo mục 8 của [conventions.md](conventions.md).
> **Issue backend:** #32 Dashboard cá nhân, #41 Thống kê tiến độ nhiệm vụ theo thành viên.
> **Issue frontend:** `TeamSync-se/teamsync-frontend` #27.
> **Use Case:** UC11 (`FR-15`), UC16 (`FR-23`, `FR-24`). **Màn hình prototype:** 7.1, 7.2.
> Các quy ước chung (định dạng lỗi, cách gửi token, định dạng thời điểm, phân trang, quyền theo nhóm) nằm ở [conventions.md](conventions.md).

| API | Mục đích | Issue BE | Cần đăng nhập |
|---|---|---|---|
| `GET /api/dashboard` | Lấy dữ liệu Dashboard cá nhân tổng hợp (`FR-23`) hoặc lọc theo một nhóm (`FR-24`) | #32 | Có |
| `GET /api/groups/{groupId}/member-task-stats` | Thống kê tiến độ nhiệm vụ theo thành viên trong một nhóm (`FR-15`, `FR-23`) | #41 | Có |

## 1. Quy tắc chung của phân hệ Dashboard

- **Danh tính người gọi:** Luôn lấy từ JWT token (`Authorization: Bearer <accessToken>`). Không nhận `userId` hay vai trò từ tham số truy vấn hoặc body.
- **Chế độ tổng hợp (`FR-23`, màn hình 7.1):** Khi không truyền `groupId` (hoặc truyền chuỗi rỗng `?groupId=`), backend tổng hợp dữ liệu từ tất cả các nhóm mà người gọi hiện đang là thành viên (`group_members`).
  - **Kịch bản phụ 2a (chưa tham gia nhóm nào):** Trả `200 OK` với cả ba phần rỗng (`items: []`, `totalItems: 0`, `tasks.totalPages: 0`). Để phân biệt *"chưa có nhóm"* với *"có nhóm nhưng chưa có việc"* và để đổ danh sách chọn `"Tất cả nhóm"` / từng nhóm, frontend gọi `GET /api/groups` (#11).
- **Chế độ lọc theo nhóm (`FR-24`, màn hình 7.2):** Khi truyền `groupId`, backend kiểm tra quyền thành viên qua cơ chế dùng chung (`GroupAccessService.requireMember`) trước khi đọc dữ liệu.
  - Nếu nhóm không tồn tại hoặc người gọi không phải thành viên hiện tại của nhóm (bao gồm người vừa bị loại khỏi nhóm): trả `404 NOT_FOUND` với `detail`: `"Không tìm thấy nhóm"` theo mục 6 của [conventions.md](conventions.md).
  - Cả ba phần (`tasks`, `upcomingDeadlines`, `upcomingMeetings`) đều chỉ chứa dữ liệu thuộc `groupId` đã chọn.
- **Thu hồi quyền tức thì (`QĐ04`, `QĐ08`):** Mọi truy vấn `tasks` và `meetings` đều ràng buộc qua bảng `group_members` của người gọi. Khi người dùng rời hoặc bị loại khỏi nhóm (#14), dù dữ liệu lịch sử (`assignee_id`, `creator_id`, `meeting_participants`) vẫn giữ nguyên trong CSDL, dữ liệu của nhóm đó lập tức không còn xuất hiện trên Dashboard (cả chế độ tổng hợp lẫn lọc theo nhóm).
- **Nhiệm vụ được giao (`tasks`):**
  - Lấy các nhiệm vụ có `assigneeId` bằng người gọi thuộc các nhóm hiện đang tham gia (và đúng `groupId` nếu đang lọc), ở trạng thái chưa hoàn thành (`"TODO"` hoặc `"IN_PROGRESS"`). Nhiệm vụ `"DONE"` không trả về.
  - Hỗ trợ phân trang qua `page` và `size` (theo mục 7 của [conventions.md](conventions.md)); không áp dụng phân trang cho `upcomingDeadlines` và `upcomingMeetings`.
  - Sắp xếp ổn định khi phân trang: `dueDate` tăng dần, sau đó `id` tăng dần.
- **Sắp đến hạn (`upcomingDeadlines`):**
  - Lấy các nhiệm vụ có `assigneeId` bằng người gọi, `status` khác `"DONE"` và `dueDate <= ngày hiện tại + 3 ngày` theo múi giờ Việt Nam (`Asia/Ho_Chi_Minh`, dùng bean `Clock` chung), **bao gồm cả nhiệm vụ đã quá hạn**.
  - Sắp xếp theo `dueDate` tăng dần, sau đó `id` tăng dần (quá hạn lâu nhất hiện trước).
  - Trả tối đa `5` mục trong `items` kèm `totalItems` là tổng số nhiệm vụ thỏa điều kiện (kể cả phần không trả về).
- **Cuộc họp sắp tới (`upcomingMeetings`):**
  - Lấy các cuộc họp thuộc các nhóm hiện đang tham gia (và đúng `groupId` nếu đang lọc) mà người gọi là người tạo (`creator_id`) hoặc nằm trong danh sách mời (`meeting_participants`).
  - Bao gồm hai loại theo định nghĩa của #31: cuộc họp đang mở bình chọn (`status = "VOTING"`) và cuộc họp đã chốt lịch chưa kết thúc (`status = "CONFIRMED"` và `confirmedEndTime > hiện tại` theo UTC qua bean `Clock`). Cuộc họp đã qua bị loại trừ.
  - Sắp xếp ổn định như Nhóm 1 ở #31 ([meetings.md](meetings.md) mục 4): trộn hai trạng thái theo thời điểm bắt đầu tăng dần (`confirmedStartTime` nếu đã chốt; `startTime` sớm nhất trong các khung giờ đề xuất nếu đang `"VOTING"`, `NULLS LAST`), sau đó `createdAt` tăng dần, rồi `id` tăng dần.
  - Trả tối đa `5` mục trong `items` kèm `totalItems` là tổng số cuộc họp thỏa điều kiện (kể cả phần không trả về).
  - `hasMyVote` cho biết người gọi đã có ít nhất một phiếu bầu ở cuộc họp này hay chưa.
- **Định dạng dữ liệu và mã lỗi:** Trường không có giá trị trả `null`, không bỏ trường. Thời điểm là chuỗi ISO 8601 UTC có hậu tố `Z`; ngày là `"yyyy-MM-dd"`. Phân hệ Dashboard không định nghĩa mã lỗi riêng, chỉ dùng mã lỗi chung ở mục 5 của [conventions.md](conventions.md).

## 2. Lấy dữ liệu Dashboard cá nhân: `GET /api/dashboard`

**Issue:** BE #32 · FE #27 · **Use Case:** UC16 (`FR-23`, `FR-24`) · **Màn hình:** 7.1, 7.2

### Tham số truy vấn (Query)

| Tham số | Bắt buộc | Kiểu | Mặc định | Quy tắc |
|---|---|---|---|---|
| `groupId` | Không | Số nguyên (`number`) | `null` | Không truyền hoặc rỗng: chế độ tổng hợp mọi nhóm đang tham gia. Có giá trị: lọc **cả ba phần** theo đúng nhóm `groupId` (phải là thành viên hiện tại của nhóm) |
| `page` | Không | Số nguyên (`number`) | `0` | Chỉ áp dụng cho `tasks`. Số trang đếm từ `0`, yêu cầu `>= 0` |
| `size` | Không | Số nguyên (`number`) | `20` | Chỉ áp dụng cho `tasks`. Số phần tử mỗi trang, từ `1` đến `100` |

### Thành công: `200 OK`

Ví dụ response ở chế độ tổng hợp (`GET /api/dashboard`):

```json
{
  "tasks": {
    "items": [
      {
        "id": 12,
        "title": "Thiết kế giao diện đăng nhập",
        "groupId": 1,
        "groupName": "Đồ án Công nghệ phần mềm",
        "status": "IN_PROGRESS",
        "dueDate": "2026-11-10"
      },
      {
        "id": 18,
        "title": "Xây dựng RESTful API cho module Giỏ hàng",
        "groupId": 2,
        "groupName": "Phát triển ứng dụng Web",
        "status": "TODO",
        "dueDate": "2026-11-11"
      }
    ],
    "page": 0,
    "size": 20,
    "totalItems": 2,
    "totalPages": 1
  },
  "upcomingDeadlines": {
    "items": [
      {
        "id": 12,
        "title": "Thiết kế giao diện đăng nhập",
        "groupId": 1,
        "groupName": "Đồ án Công nghệ phần mềm",
        "status": "IN_PROGRESS",
        "dueDate": "2026-11-10"
      },
      {
        "id": 18,
        "title": "Xây dựng RESTful API cho module Giỏ hàng",
        "groupId": 2,
        "groupName": "Phát triển ứng dụng Web",
        "status": "TODO",
        "dueDate": "2026-11-11"
      }
    ],
    "totalItems": 2
  },
  "upcomingMeetings": {
    "items": [
      {
        "id": 10,
        "groupId": 1,
        "groupName": "Đồ án Công nghệ phần mềm",
        "title": "Họp kiểm tra tiến độ",
        "status": "CONFIRMED",
        "confirmedStartTime": "2026-11-10T07:00:00Z",
        "confirmedEndTime": "2026-11-10T08:00:00Z",
        "externalLink": "https://meet.google.com/cnpm-sync",
        "hasMyVote": true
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
        "hasMyVote": false
      }
    ],
    "totalItems": 2
  }
}
```

Ví dụ response ở chế độ lọc theo nhóm (`GET /api/dashboard?groupId=1&page=0&size=20`):

```json
{
  "tasks": {
    "items": [
      {
        "id": 12,
        "title": "Thiết kế giao diện đăng nhập",
        "groupId": 1,
        "groupName": "Đồ án Công nghệ phần mềm",
        "status": "IN_PROGRESS",
        "dueDate": "2026-11-10"
      }
    ],
    "page": 0,
    "size": 20,
    "totalItems": 1,
    "totalPages": 1
  },
  "upcomingDeadlines": {
    "items": [
      {
        "id": 12,
        "title": "Thiết kế giao diện đăng nhập",
        "groupId": 1,
        "groupName": "Đồ án Công nghệ phần mềm",
        "status": "IN_PROGRESS",
        "dueDate": "2026-11-10"
      }
    ],
    "totalItems": 1
  },
  "upcomingMeetings": {
    "items": [
      {
        "id": 10,
        "groupId": 1,
        "groupName": "Đồ án Công nghệ phần mềm",
        "title": "Họp kiểm tra tiến độ",
        "status": "CONFIRMED",
        "confirmedStartTime": "2026-11-10T07:00:00Z",
        "confirmedEndTime": "2026-11-10T08:00:00Z",
        "externalLink": "https://meet.google.com/cnpm-sync",
        "hasMyVote": true
      }
    ],
    "totalItems": 1
  }
}
```

| Trường | Kiểu | Mô tả |
|---|---|---|
| `tasks` | `object` | Danh sách có phân trang nhiệm vụ chưa hoàn thành được giao cho người gọi |
| `tasks.items` | `object[]` | Các nhiệm vụ trong trang hiện tại |
| `tasks.page` | `number` | Chỉ số trang hiện tại (đếm từ `0`) |
| `tasks.size` | `number` | Kích thước trang đã yêu cầu |
| `tasks.totalItems` | `number` | Tổng số nhiệm vụ thỏa điều kiện |
| `tasks.totalPages` | `number` | Tổng số trang (`0` khi `totalItems = 0`) |
| `tasks.items[].id` | `number` | ID nhiệm vụ |
| `tasks.items[].title` | `string` | Tên nhiệm vụ |
| `tasks.items[].groupId` | `number` | ID nhóm của nhiệm vụ |
| `tasks.items[].groupName` | `string` | Tên nhóm của nhiệm vụ |
| `tasks.items[].status` | `"TODO" \| "IN_PROGRESS"` | Trạng thái nhiệm vụ |
| `tasks.items[].dueDate` | `string` | Hạn chót định dạng `"yyyy-MM-dd"` |
| `upcomingDeadlines` | `object` | Khối nhiệm vụ quá hạn chưa xong và sắp đến hạn trong 3 ngày tới |
| `upcomingDeadlines.items` | `object[]` | Tối đa `5` phần tử, cùng cấu trúc 6 trường với `tasks.items[]` |
| `upcomingDeadlines.totalItems` | `number` | Tổng số nhiệm vụ thỏa điều kiện (kể cả ngoài 5 mục trả về) |
| `upcomingMeetings` | `object` | Khối cuộc họp sắp tới hoặc đang bình chọn mà người gọi tạo hoặc được mời |
| `upcomingMeetings.items` | `object[]` | Tối đa `5` phần tử |
| `upcomingMeetings.items[].id` | `number` | ID cuộc họp |
| `upcomingMeetings.items[].groupId` | `number` | ID nhóm của cuộc họp |
| `upcomingMeetings.items[].groupName` | `string` | Tên nhóm của cuộc họp |
| `upcomingMeetings.items[].title` | `string` | Tiêu đề cuộc họp |
| `upcomingMeetings.items[].status` | `"VOTING" \| "CONFIRMED"` | Trạng thái cuộc họp |
| `upcomingMeetings.items[].confirmedStartTime` | `string \| null` | Thời điểm bắt đầu đã chốt, UTC (`null` nếu `VOTING`) |
| `upcomingMeetings.items[].confirmedEndTime` | `string \| null` | Thời điểm kết thúc đã chốt, UTC (`null` nếu `VOTING`) |
| `upcomingMeetings.items[].externalLink` | `string \| null` | Liên kết phòng họp trực tuyến (`null` nếu không có) |
| `upcomingMeetings.items[].hasMyVote` | `boolean` | Người gọi đã có ít nhất một phiếu bình chọn trong cuộc họp này hay chưa |
| `upcomingMeetings.totalItems` | `number` | Tổng số cuộc họp thỏa điều kiện (kể cả ngoài 5 mục trả về) |

### Lỗi và thứ tự kiểm tra

Thứ tự kiểm tra: `401` → lỗi tham số (`400`) → `404`.

| HTTP | `code` | Khi nào | Frontend hiển thị |
|---|---|---|---|
| `401` | `UNAUTHORIZED` | Thiếu token, token sai hoặc hết hạn | Xóa token, chuyển về `/login` |
| `400` | `BAD_REQUEST` | `groupId`, `page` hoặc `size` không phải số nguyên hợp lệ | Hiện `detail` hoặc bỏ tham số không hợp lệ |
| `400` | `VALIDATION_ERROR` | `page < 0`, `size < 1` hoặc `size > 100`; `errors[].field` là `page` hoặc `size` | Hiện `detail` / kiểm tra tham số phân trang |
| `404` | `NOT_FOUND` | Nhóm không tồn tại hoặc người gọi không thuộc nhóm `groupId` (`detail`: `"Không tìm thấy nhóm"`) | Hiện thông báo không tìm thấy nhóm kèm nút xóa bộ lọc về tổng hợp |

## 3. Thống kê tiến độ nhiệm vụ theo thành viên: `GET /api/groups/{groupId}/member-task-stats`

**Issue:** BE #41 · **Use Case:** UC11 (`FR-15`), UC16 (`FR-23`)

Mọi thành viên hiện tại của nhóm (`LEADER`, `MEMBER`) đều gọi được API này (kiểm tra qua `GroupAccessService.requireMember`). API chỉ đọc dữ liệu từ `group_members`, `users` và `tasks`, không hỗ trợ phân trang và không bao gồm biểu đồ lịch sử theo mốc thời gian.

### Tham số đường dẫn (Path)

| Tham số | Bắt buộc | Kiểu | Mô tả |
|---|---|---|---|
| `groupId` | Có | Số nguyên (`number`) | ID nhóm cần thống kê tiến độ nhiệm vụ |

### Quy tắc tính số liệu và sắp xếp

- **Phạm vi nhóm (`QĐ02`, `QĐ04`):** Chỉ tính các nhiệm vụ có `tasks.group_id = groupId`; không cộng lẫn nhiệm vụ ở nhóm khác.
- **5 bộ đếm** (áp dụng cho từng thành viên theo `tasks.assignee_id` và cho `summary`):
  - `todoCount`: số nhiệm vụ có `status = "TODO"`.
  - `inProgressCount`: số nhiệm vụ có `status = "IN_PROGRESS"`.
  - `doneCount`: số nhiệm vụ có `status = "DONE"`.
  - `totalTasks`: bằng `todoCount + inProgressCount + doneCount`.
  - `overdueCount`: số nhiệm vụ có `status` thuộc `("TODO", "IN_PROGRESS")` **và** `dueDate < hôm nay` theo múi giờ Việt Nam (`Asia/Ho_Chi_Minh`, suy ra từ bean `Clock` chung kể cả khi `Clock` đặt zone UTC). Nhiệm vụ `"DONE"` hoặc có `dueDate == hôm nay` **không** được tính là trễ hạn.
- **Danh sách `members` (không phân trang):**
  - Chứa toàn bộ thành viên hiện tại của nhóm; thành viên chưa có nhiệm vụ nào vẫn xuất hiện với cả 5 bộ đếm bằng `0`.
  - Sắp xếp đồng nhất với `GET /api/groups/{groupId}/members` (#14): `LEADER` đứng đầu, sau đó `joinedAt` tăng dần, rồi `id` dòng `group_members` tăng dần.
- **Thành viên đã rời hoặc bị loại khỏi nhóm (#14):**
  - Không xuất hiện trong mảng `members`.
  - Nhiệm vụ lịch sử của họ trong nhóm chưa được phân công lại **vẫn được tính** trong `summary` để khớp với tổng nhiệm vụ ở `GET /api/groups/{groupId}/tasks` (#23).
  - > **Lưu ý quan trọng cho frontend:** Tổng từng bộ đếm trên mảng `members` có thể **nhỏ hơn** giá trị tương ứng trong `summary` do nhiệm vụ lịch sử của người đã rời nhóm. Frontend **phải lấy số tổng của nhóm từ `summary`**, không tự cộng dồn từ `members`.
- **Nhóm chưa có nhiệm vụ nào:** Trả `200 OK` với `summary` toàn bộ là `0`, `members` vẫn chứa đầy đủ thành viên hiện tại với 5 bộ đếm bằng `0`.

### Thành công: `200 OK`

Ví dụ response khi nhóm có 3 thành viên hiện tại (một thành viên chưa có nhiệm vụ) và 1 nhiệm vụ lịch sử `TODO` quá hạn thuộc về người đã rời nhóm (`summary` lớn hơn tổng trên `members` đúng 1 nhiệm vụ `TODO` quá hạn):

```json
{
  "groupId": 1,
  "summary": {
    "totalTasks": 6,
    "todoCount": 2,
    "inProgressCount": 2,
    "doneCount": 2,
    "overdueCount": 2
  },
  "members": [
    {
      "userId": 1,
      "fullName": "Nguyễn Minh Tuấn",
      "role": "LEADER",
      "totalTasks": 3,
      "todoCount": 1,
      "inProgressCount": 1,
      "doneCount": 1,
      "overdueCount": 1
    },
    {
      "userId": 2,
      "fullName": "Phạm Đức An",
      "role": "MEMBER",
      "totalTasks": 2,
      "todoCount": 0,
      "inProgressCount": 1,
      "doneCount": 1,
      "overdueCount": 0
    },
    {
      "userId": 3,
      "fullName": "Lê Thu Hà",
      "role": "MEMBER",
      "totalTasks": 0,
      "todoCount": 0,
      "inProgressCount": 0,
      "doneCount": 0,
      "overdueCount": 0
    }
  ]
}
```

| Trường | Kiểu | Mô tả |
|---|---|---|
| `groupId` | `number` | ID nhóm được thống kê |
| `summary` | `object` | Tổng hợp toàn nhóm (gồm cả nhiệm vụ lịch sử của người đã rời nhóm) |
| `summary.totalTasks` | `number` | Tổng số nhiệm vụ (`todoCount + inProgressCount + doneCount`) |
| `summary.todoCount` | `number` | Số nhiệm vụ trạng thái `"TODO"` |
| `summary.inProgressCount` | `number` | Số nhiệm vụ trạng thái `"IN_PROGRESS"` |
| `summary.doneCount` | `number` | Số nhiệm vụ trạng thái `"DONE"` |
| `summary.overdueCount` | `number` | Số nhiệm vụ `"TODO"` hoặc `"IN_PROGRESS"` có `dueDate < hôm nay` (`Asia/Ho_Chi_Minh`) |
| `members` | `object[]` | Thống kê theo từng thành viên hiện tại (không phân trang) |
| `members[].userId` | `number` | ID người dùng |
| `members[].fullName` | `string` | Họ tên hiển thị |
| `members[].role` | `"LEADER" \| "MEMBER"` | Vai trò hiện tại trong nhóm |
| `members[].totalTasks` | `number` | Tổng số nhiệm vụ của thành viên (`todoCount + inProgressCount + doneCount`) |
| `members[].todoCount` | `number` | Số nhiệm vụ trạng thái `"TODO"` của thành viên |
| `members[].inProgressCount` | `number` | Số nhiệm vụ trạng thái `"IN_PROGRESS"` của thành viên |
| `members[].doneCount` | `number` | Số nhiệm vụ trạng thái `"DONE"` của thành viên |
| `members[].overdueCount` | `number` | Số nhiệm vụ trễ hạn của thành viên (cùng quy tắc với `summary.overdueCount`) |

### Lỗi và thứ tự kiểm tra

Thứ tự kiểm tra: `401` → `400` → `404`.

| HTTP | `code` | Khi nào | Frontend hiển thị |
|---|---|---|---|
| `401` | `UNAUTHORIZED` | Thiếu token, token sai hoặc hết hạn | Xóa token, chuyển về `/login` |
| `400` | `BAD_REQUEST` | `groupId` không phải số nguyên hợp lệ | Hiện `detail` |
| `404` | `NOT_FOUND` | Nhóm không tồn tại hoặc người gọi không thuộc nhóm / vừa bị loại (`detail`: `"Không tìm thấy nhóm"`) | Hiện thông báo không tìm thấy nhóm |

## 4. Luồng sử dụng phía frontend và phạm vi Milestone 1

### Luồng màn hình

1. **Dashboard cá nhân tổng hợp (màn hình 7.1 — `/dashboard`):**
   - Gọi song song `GET /api/groups` (#11) và `GET /api/dashboard?page=0&size=20`.
   - Nếu `GET /api/groups` trả rỗng: hiển thị trạng thái trống kèm nút dẫn tới `/groups` ("Tạo nhóm" / "Nhóm của tôi") và `/invitations` ("Xem lời mời"), theo kịch bản phụ 2a của UC16.
   - Đổ danh sách nhóm từ `GET /api/groups` vào dropdown lọc nhóm (`"Tất cả nhóm"` + từng nhóm).
   - Hiển thị 3 khối dữ liệu: bảng **"Nhiệm vụ được giao"** (`tasks.items` kèm phân trang từ `tasks.page`, `tasks.size`, `tasks.totalItems`, `tasks.totalPages`; link `"Chi tiết"` tới `/groups/[groupId]/tasks/[taskId]`), thẻ **"Sắp đến hạn"** (`upcomingDeadlines.items` kèm nhãn đếm theo `upcomingDeadlines.totalItems`), thẻ **"Cuộc họp sắp tới"** (`upcomingMeetings.items` kèm nhãn đếm theo `upcomingMeetings.totalItems`, link `"Bình chọn"` khi `status === "VOTING" && !hasMyVote` hoặc `"Chi tiết"`, nút `"Vào họp"` mở `externalLink` khi `externalLink !== null`).
2. **Dashboard lọc theo nhóm (màn hình 7.2 — `/dashboard?group=[groupId]`):**
   - Khi người dùng chọn một nhóm trong dropdown, đặt lại `page = 0` và gọi `GET /api/dashboard?groupId={groupId}&page=0&size=20`.
   - Khi bấm `"Xóa bộ lọc"` hoặc chọn `"Tất cả nhóm"`, đặt lại `page = 0` và gọi lại `GET /api/dashboard?page=0&size=20`.
   - Nếu nhận `404 NOT_FOUND` (nhóm không hợp lệ hoặc vừa bị loại khỏi nhóm), hiển thị thông báo rõ ràng và cho phép quay về chế độ tổng hợp.

### Ngoài phạm vi Milestone 1 (không thuộc issue #32)

- Ô `"Tìm nhanh..."` trên đầu trang prototype 7.1.
- Ô đánh dấu trước tên nhiệm vụ và dòng mô tả phụ dưới tên nhiệm vụ trong bảng nhiệm vụ.
- Dòng `"Đồng bộ theo thời gian thực"` (Milestone 1 dùng REST + nút làm mới gọi lại API).
- Biểu tượng chuông thông báo ở thanh trên cùng (thuộc phân hệ thông báo `#26`).
