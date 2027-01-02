# Hợp đồng API: phân hệ nhiệm vụ (F3)

> **Hiệu lực:** khi được merge vào `main`. Muốn thay đổi thì mở pull request theo mục 8 của [conventions.md](conventions.md).
> **Issue backend:** #20 Tạo và sửa nhiệm vụ, #21 Phân công nhiệm vụ, #22 Cập nhật trạng thái nhiệm vụ, #23 Xem danh sách và chi tiết nhiệm vụ.
> **Issue frontend:** `TeamSync-se/teamsync-frontend` #17–#20.
> **Use Case:** UC10, UC11. **Màn hình prototype:** 6.1–6.3.
> Các quy ước chung (định dạng lỗi, cách gửi token, định dạng thời điểm, phân trang, quyền theo nhóm) nằm ở [conventions.md](conventions.md). Hợp đồng thông báo trong ứng dụng (#26) nằm ở file riêng `notifications.md`.

| API | Mục đích | Issue BE | Cần đăng nhập |
|---|---|---|---|
| `POST /api/groups/{groupId}/tasks` | Tạo nhiệm vụ mới và phân công người phụ trách | #20 | Có |
| `GET /api/groups/{groupId}/tasks` | Danh sách nhiệm vụ của nhóm (tìm kiếm, lọc, phân trang) | #23 | Có |
| `GET /api/groups/{groupId}/tasks/{taskId}` | Chi tiết một nhiệm vụ | #23 | Có |
| `PATCH /api/groups/{groupId}/tasks/{taskId}` | Sửa thông tin nhiệm vụ (`title`, `description`, `dueDate`) | #20 | Có |
| `PATCH /api/groups/{groupId}/tasks/{taskId}/assignee` | Phân công lại người phụ trách | #21 | Có |
| `PATCH /api/groups/{groupId}/tasks/{taskId}/status` | Cập nhật trạng thái nhiệm vụ | #22 | Có |

## 1. Quy tắc chung của phân hệ nhiệm vụ

- **Phân quyền theo vai trò (QĐ03, QĐ04, QĐ05, dùng cơ chế chung ở #12):**
  - **Xem danh sách và chi tiết (`GET`):** Mọi thành viên hiện tại của nhóm (`LEADER` và `MEMBER`).
  - **Tạo nhiệm vụ, sửa thông tin và phân công lại:** Chỉ Trưởng nhóm (`LEADER`). Thành viên thường (`MEMBER`) gọi các API này nhận `403 FORBIDDEN`.
  - **Cập nhật trạng thái (`status`):** Người phụ trách hiện tại của nhiệm vụ (`assignee`, còn thuộc nhóm) **hoặc** Trưởng nhóm (`LEADER`). Thành viên thường không phải `assignee` nhận `403 FORBIDDEN`.
  - **Không có API xóa nhiệm vụ** (PA02 không yêu cầu).
- **Người phụ trách (`assignee`):** Mỗi nhiệm vụ luôn có **đúng một** người phụ trách ngay từ khi tạo (`assignee` không bao giờ `null`); không có thao tác bỏ phân công. Khi tạo mới (#20) hoặc phân công lại (#21), `assigneeId` bắt buộc phải là thành viên **hiện còn thuộc nhóm** `groupId`.
- **Thành viên đã rời / bị loại khỏi nhóm (#14):**
  - Khi đọc danh sách hoặc chi tiết nhiệm vụ, `assignee` và `creator` vẫn trả đầy đủ `{ id, fullName }` từ tài khoản người dùng để giữ lịch sử công việc, kể cả khi người đó không còn trong nhóm.
  - Người đã rời nhóm gọi bất kỳ API nào của nhóm `groupId` (kể cả nhiệm vụ từng được giao cho mình) đều nhận `404 NOT_FOUND` theo mục 6 của [conventions.md](conventions.md).
  - Không thể giao mới hoặc phân công lại nhiệm vụ cho người đã rời nhóm (`400 VALIDATION_ERROR` trên trường `assigneeId`).
  - Trưởng nhóm vẫn sửa được `title`, `description`, `dueDate`, `status` hoặc phân công lại cho thành viên hiện tại đối với nhiệm vụ có `assignee` cũ đã rời nhóm.
- **Trạng thái nhiệm vụ (`status`):** Gồm ba giá trị cố định:

  | Giá trị API | Nhãn tiếng Việt thống nhất | Ghi chú |
  |---|---|---|
  | `"TODO"` | Cần làm | Trạng thái mặc định khi mới tạo *(prototype 6.1 ghi "Chưa thực hiện", UC11 ghi "Cần làm"; frontend dùng thống nhất một nhãn)* |
  | `"IN_PROGRESS"` | Đang thực hiện | Nhiệm vụ đang được triển khai |
  | `"DONE"` | Hoàn thành | Nhiệm vụ đã hoàn tất |

  Mọi phép chuyển giữa ba trạng thái đều hợp lệ (kể cả chuyển ngược từ `"DONE"` về `"IN_PROGRESS"` hoặc `"TODO"` khi cần làm lại).
- **Thời gian và hạn chót:**
  - `dueDate` là chuỗi ngày không kèm giờ `"yyyy-MM-dd"` (ví dụ `"2026-11-30"`). Mọi so sánh hạn chót với "ngày hiện tại" (`dueDate < hôm nay`) tính theo múi giờ Việt Nam (`Asia/Ho_Chi_Minh`) qua bean `Clock` dùng chung ở backend. `dueDate` bằng đúng ngày hiện tại là hợp lệ.
  - `createdAt` và `updatedAt` là chuỗi thời điểm ISO 8601 UTC có hậu tố `Z` (ví dụ `"2026-11-26T08:00:00Z"`).
- **Tham số đường dẫn và mã lỗi:**
  - `groupId` hoặc `taskId` không phải số nguyên hợp lệ → `400 BAD_REQUEST`.
  - Người gọi không thuộc nhóm `groupId`, nhóm không tồn tại, hoặc `taskId` không tồn tại / thuộc nhóm khác → `404 NOT_FOUND` (không tiết lộ nhóm hay nhiệm vụ của nhóm khác).
  - Phân hệ nhiệm vụ **không định nghĩa mã lỗi riêng**, chỉ dùng các mã lỗi chung ở mục 5 của [conventions.md](conventions.md). Các lỗi ràng buộc trên trường nhập liệu (kể cả `assigneeId` không tồn tại / không thuộc nhóm, `dueDate` ở quá khứ, hoặc `status` không hợp lệ ở body `PATCH`) đều trả `400 VALIDATION_ERROR` kèm mảng `errors` để frontend hiển thị ngay dưới ô nhập tương ứng.
- **Thông báo trong ứng dụng (tích hợp ở #26):** Khi #26 được triển khai và tích hợp, các thao tác nhiệm vụ phát sinh thông báo sau khi giao dịch chính commit theo các quy tắc dưới đây. Phần tạo, lưu và phân phối thông báo thuộc #26 (không cài đặt trong phạm vi #20–#22):
  - Tạo nhiệm vụ (#20) hoặc phân công sang người phụ trách mới (#21): phát sinh thông báo `TASK_ASSIGNED` cho `assignee` mới (không tạo nếu người thao tác tự giao cho chính mình `actorId == assigneeId` hoặc gán lại đúng `assignee` hiện tại; chỉ tạo khi `assignee` còn thuộc nhóm).
  - Đổi trạng thái sang giá trị mới (#22) hoặc đổi `dueDate` sang ngày mới (#20): phát sinh thông báo `TASK_UPDATED` cho `assignee` (nếu `assigneeId != actorId` và còn thuộc nhóm) và cho `creator` (nếu `creatorId != actorId`, `creatorId != assigneeId` và còn thuộc nhóm). Chỉ sửa `title` hoặc `description` thì không sinh thông báo.

## 2. Cấu trúc dùng chung: Chi tiết nhiệm vụ

Cấu trúc này được dùng chung cho response của `POST /api/groups/{groupId}/tasks` (`201 Created`), `GET /api/groups/{groupId}/tasks/{taskId}` (`200 OK`), `PATCH /api/groups/{groupId}/tasks/{taskId}` (`200 OK`), `PATCH /api/groups/{groupId}/tasks/{taskId}/assignee` (`200 OK`) và `PATCH /api/groups/{groupId}/tasks/{taskId}/status` (`200 OK`). Trường `description` khi trống luôn trả `null`, không bỏ trường.

```json
{
  "id": 12,
  "groupId": 3,
  "title": "Thiết kế giao diện đăng nhập",
  "description": "Nghiên cứu yêu cầu người dùng và xây dựng bản vẽ thiết kế giao diện đăng nhập theo chuẩn Slate Design.",
  "status": "IN_PROGRESS",
  "dueDate": "2026-11-30",
  "assignee": {
    "id": 2,
    "fullName": "Phạm Đức An"
  },
  "creator": {
    "id": 1,
    "fullName": "Nguyễn Minh Tuấn"
  },
  "createdAt": "2026-11-26T08:00:00Z",
  "updatedAt": "2026-11-27T03:15:00Z"
}
```

| Trường | Kiểu | Mô tả |
|---|---|---|
| `id` | `number` | ID nhiệm vụ |
| `groupId` | `number` | ID nhóm chứa nhiệm vụ |
| `title` | `string` | Tên nhiệm vụ |
| `description` | `string \| null` | Mô tả chi tiết công việc (`null` nếu không có mô tả) |
| `status` | `"TODO" \| "IN_PROGRESS" \| "DONE"` | Trạng thái thực hiện hiện tại |
| `dueDate` | `string` | Hạn chót định dạng `"yyyy-MM-dd"` |
| `assignee` | `{ id: number, fullName: string }` | Thành viên đang phụ trách nhiệm vụ |
| `creator` | `{ id: number, fullName: string }` | Người tạo nhiệm vụ |
| `createdAt` | `string` | Thời điểm tạo (UTC) |
| `updatedAt` | `string` | Thời điểm cập nhật gần nhất (UTC) |

## 3. Tạo nhiệm vụ: `POST /api/groups/{groupId}/tasks`

**Issue:** BE #20 · FE #17, #18 · **Use Case:** UC10 · **Màn hình:** 6.3

Chỉ Trưởng nhóm (`LEADER`) được tạo nhiệm vụ. Người tạo (`creator`) luôn lấy từ JWT token, không nhận từ body.

### Gửi lên

```json
{
  "title": "Thiết kế giao diện đăng nhập",
  "description": "Nghiên cứu yêu cầu người dùng và xây dựng bản vẽ thiết kế giao diện đăng nhập theo chuẩn Slate Design.",
  "dueDate": "2026-11-30",
  "assigneeId": 2
}
```

| Trường | Bắt buộc | Quy tắc |
|---|---|---|
| `title` | Có | Backend `trim` hai đầu; không được trống hoặc chỉ có khoảng trắng; tối đa 255 ký tự (tính sau khi `trim`) |
| `description` | Không | Chuỗi văn bản tùy chọn (`TEXT`); backend `trim` hai đầu; không truyền, `null`, `""` hoặc chỉ khoảng trắng thì lưu thành `null` |
| `dueDate` | Có | Chuỗi ngày đúng định dạng `"yyyy-MM-dd"`; không được trước ngày hiện tại theo giờ Việt Nam (`dueDate >= hôm nay`) |
| `assigneeId` | Có | Số nguyên ID người dùng; phải tồn tại và hiện là thành viên của nhóm `groupId` |

### Thành công: `201 Created`

Trả về cấu trúc **Chi tiết nhiệm vụ** (mục 2) với `status: "TODO"` và `updatedAt` bằng `createdAt`.

### Lỗi và thứ tự kiểm tra

Thứ tự kiểm tra: `401` → lỗi cú pháp & ràng buộc tĩnh đầu vào (`400 BAD_REQUEST`, `400 VALIDATION_ERROR` khi thiếu/trống/quá 255 ký tự `title`, thiếu `dueDate` hoặc thiếu `assigneeId`) → kiểm tra thành viên nhóm (`404`) → kiểm tra vai trò `LEADER` (`403`) → kiểm tra ràng buộc nghiệp vụ (`400 VALIDATION_ERROR` khi `dueDate` ở quá khứ hoặc `assigneeId` không tồn tại / không thuộc nhóm `groupId`, gom chung các lỗi cùng bước vào `errors`).

*(Việc kiểm tra quyền nhóm của người gọi trước bước kiểm tra nghiệp vụ giúp người ngoài nhóm hoặc thành viên thường không dò được ID nào thuộc nhóm; các lỗi nghiệp vụ ở bước cuối được gom chung để trả về một lần).*

| HTTP | `code` | Khi nào | Frontend hiển thị |
|---|---|---|---|
| 401 | `UNAUTHORIZED` | Thiếu token, token sai hoặc hết hạn | Xóa token, chuyển về `/login` |
| 400 | `BAD_REQUEST` | Body không phải JSON hợp lệ, `dueDate` sai định dạng `"yyyy-MM-dd"`, hoặc `groupId` / các trường dữ liệu sai kiểu | Hiện `detail` |
| 400 | `VALIDATION_ERROR` | Vi phạm ràng buộc trường (`title`, `dueDate`, `assigneeId` thiếu / không tồn tại / không thuộc nhóm `groupId`) | Hiện lỗi theo `errors[].field` dưới từng ô nhập |
| 404 | `NOT_FOUND` | Nhóm không tồn tại hoặc người gọi không thuộc nhóm `groupId` | Hiện `detail` |
| 403 | `FORBIDDEN` | Người gọi thuộc nhóm nhưng không phải `LEADER` | Ẩn nút tạo hoặc hiện thông báo không có quyền |

Ví dụ lỗi `400 VALIDATION_ERROR`:

```json
{
  "type": "about:blank",
  "title": "Bad Request",
  "status": 400,
  "detail": "Dữ liệu không hợp lệ",
  "instance": "/api/groups/3/tasks",
  "code": "VALIDATION_ERROR",
  "timestamp": "2026-11-26T08:00:00Z",
  "errors": [
    { "field": "dueDate", "message": "Hạn chót không được ở trong quá khứ" },
    { "field": "assigneeId", "message": "Người phụ trách phải là thành viên của nhóm" }
  ]
}
```

## 4. Danh sách nhiệm vụ của nhóm: `GET /api/groups/{groupId}/tasks`

**Issue:** BE #23 · FE #20 · **Use Case:** UC11 (FR-15) · **Màn hình:** 6.1

Mọi thành viên hiện tại của nhóm (`LEADER` và `MEMBER`) đều gọi được API này. Hỗ trợ tìm kiếm theo tên, lọc theo trạng thái và người phụ trách, có phân trang.

### Tham số truy vấn (Query)

Các bộ lọc là tùy chọn và kết hợp đồng thời (`AND`); không truyền bộ lọc nào thì trả toàn bộ nhiệm vụ của nhóm.

| Tham số | Bắt buộc | Mặc định | Quy tắc |
|---|---|---|---|
| `q` | Không | — | Tìm theo `title` chứa chuỗi con, không phân biệt chữ hoa/thường. Backend `trim` hai đầu; chuỗi rỗng hoặc chỉ khoảng trắng được coi như không lọc |
| `status` | Không | — | Một trong `TODO`, `IN_PROGRESS`, `DONE` |
| `assigneeId` | Không | — | Số nguyên ID người phụ trách. Nếu người đó không có nhiệm vụ nào trong nhóm thì trả danh sách rỗng (`items: []`, `totalItems: 0`), không báo lỗi |
| `page` | Không | `0` | Số nguyên `>= 0` |
| `size` | Không | `20` | Số nguyên từ `1` đến `100` |

### Quy tắc sắp xếp (ổn định khi phân trang)

Sắp xếp theo `dueDate` tăng dần, sau đó `id` tăng dần (nhiệm vụ quá hạn hoặc gần hạn chót nhất hiển thị lên đầu).

### Thành công: `200 OK`

```json
{
  "items": [
    {
      "id": 11,
      "title": "Hoàn thiện Use Case",
      "status": "DONE",
      "dueDate": "2026-11-25",
      "assignee": {
        "id": 3,
        "fullName": "Trần Thanh Bình"
      },
      "creator": {
        "id": 1,
        "fullName": "Nguyễn Minh Tuấn"
      },
      "createdAt": "2026-11-20T03:00:00Z"
    },
    {
      "id": 12,
      "title": "Thiết kế giao diện đăng nhập",
      "status": "IN_PROGRESS",
      "dueDate": "2026-11-30",
      "assignee": {
        "id": 2,
        "fullName": "Phạm Đức An"
      },
      "creator": {
        "id": 1,
        "fullName": "Nguyễn Minh Tuấn"
      },
      "createdAt": "2026-11-26T08:00:00Z"
    }
  ],
  "page": 0,
  "size": 20,
  "totalItems": 2,
  "totalPages": 1
}
```

Mỗi phần tử trong `items` gồm đúng 7 trường (`id`, `title`, `status`, `dueDate`, `assignee`, `creator`, `createdAt`) phục vụ bảng danh sách ở màn hình 6.1; `description` và `updatedAt` xem tại API chi tiết nhiệm vụ (mục 5).

### Lỗi và thứ tự kiểm tra

Thứ tự kiểm tra: `401` → lỗi tham số (`400 BAD_REQUEST`, `400 VALIDATION_ERROR`) → `404`.

| HTTP | `code` | Khi nào |
|---|---|---|
| 401 | `UNAUTHORIZED` | Thiếu token, token sai hoặc hết hạn |
| 400 | `BAD_REQUEST` | `status` không thuộc `TODO`, `IN_PROGRESS`, `DONE`; hoặc `groupId`, `assigneeId`, `page`, `size` không phải số nguyên |
| 400 | `VALIDATION_ERROR` | `page < 0`, `size < 1`, `size > 100`, hoặc `q` chứa ký tự NUL (`%00`); `errors[].field` là `page`, `size` hoặc `q` |
| 404 | `NOT_FOUND` | Nhóm không tồn tại hoặc người gọi không thuộc nhóm `groupId` |

## 5. Chi tiết nhiệm vụ: `GET /api/groups/{groupId}/tasks/{taskId}`

**Issue:** BE #23 · FE #20 · **Use Case:** UC11 (FR-15) · **Màn hình:** 6.2

Mọi thành viên hiện tại của nhóm đều gọi được API này. Không có query hay body.

### Thành công: `200 OK`

Trả về cấu trúc **Chi tiết nhiệm vụ** (mục 2).

### Lỗi và thứ tự kiểm tra

Thứ tự kiểm tra: `401` → lỗi tham số (`400 BAD_REQUEST`) → `404`.

| HTTP | `code` | Khi nào |
|---|---|---|
| 401 | `UNAUTHORIZED` | Thiếu token, token sai hoặc hết hạn |
| 400 | `BAD_REQUEST` | `groupId` hoặc `taskId` không phải số |
| 404 | `NOT_FOUND` | Người gọi không thuộc nhóm `groupId`, hoặc `taskId` không tồn tại / không thuộc nhóm `groupId` |

## 6. Sửa thông tin nhiệm vụ: `PATCH /api/groups/{groupId}/tasks/{taskId}`

**Issue:** BE #20 · FE #17 · **Use Case:** UC10 kịch bản 3a · **Màn hình:** 6.2

Chỉ Trưởng nhóm (`LEADER`) được sửa thông tin nhiệm vụ. API này chỉ cập nhật `title`, `description`, `dueDate`; đổi người phụ trách đi qua mục 7 (`PATCH .../assignee`), đổi trạng thái đi qua mục 8 (`PATCH .../status`).

### Gửi lên

Body phải chứa **ít nhất một** trong ba trường `title`, `description`, `dueDate`; trường không gửi lên được giữ nguyên giá trị cũ:

```json
{
  "title": "Thiết kế giao diện đăng nhập và đăng ký",
  "description": "Cập nhật bổ sung trạng thái báo lỗi dưới từng ô nhập.",
  "dueDate": "2026-12-02"
}
```

| Trường | Bắt buộc | Quy tắc khi gửi lên |
|---|---|---|
| `title` | Không | Không truyền: **giữ nguyên**. Nếu có truyền: không được là `null`, không được trống hoặc chỉ khoảng trắng, tối đa 255 ký tự sau khi `trim` hai đầu |
| `description` | Không | - Không truyền: **giữ nguyên** mô tả cũ.<br>- Gửi `null`, `""` hoặc chỉ khoảng trắng: **xóa** mô tả (lưu `null`).<br>- Gửi chuỗi có nội dung: backend `trim` hai đầu rồi lưu |
| `dueDate` | Không | Không truyền: **giữ nguyên** (kể cả khi `dueDate` cũ đã ở quá khứ, sửa `title`/`description` mà không gửi `dueDate` vẫn hợp lệ). Nếu có truyền: không được là `null`, phải đúng định dạng `"yyyy-MM-dd"` và `dueDate >= hôm nay` theo giờ Việt Nam |

Gửi body rỗng `{}` (không có trường nào trong ba trường trên) trả `400 VALIDATION_ERROR` với `errors: [{ "field": null, "message": "..." }]`.

### Thành công: `200 OK`

Trả về cấu trúc **Chi tiết nhiệm vụ** (mục 2) với `updatedAt` mới. Khi đã tích hợp #26, nếu `dueDate` thay đổi sang ngày khác với giá trị cũ thì thao tác này phát sinh thông báo `TASK_UPDATED` theo quy tắc ở mục 1.

### Lỗi và thứ tự kiểm tra

Thứ tự kiểm tra: `401` → lỗi cú pháp & ràng buộc tĩnh trên body/tham số (`400 BAD_REQUEST`, `400 VALIDATION_ERROR` cho body rỗng `{}`, `title`/`dueDate` gửi `null`, hoặc `title` trống / quá 255 ký tự) → `404` → `403` → kiểm tra nghiệp vụ (`400 VALIDATION_ERROR` khi `dueDate` gửi lên ở quá khứ).

| HTTP | `code` | Khi nào | Frontend hiển thị |
|---|---|---|---|
| 401 | `UNAUTHORIZED` | Thiếu token, token sai hoặc hết hạn | Xóa token, chuyển về `/login` |
| 400 | `BAD_REQUEST` | Body không phải JSON hợp lệ, `dueDate` sai định dạng `"yyyy-MM-dd"`, hoặc `groupId` / `taskId` / các trường dữ liệu sai kiểu | Hiện `detail` |
| 400 | `VALIDATION_ERROR` | Body rỗng `{}` (`field: null`), `title` / `dueDate` gửi `null`, `title` trống hoặc quá 255 ký tự, hoặc `dueDate` ở quá khứ | Hiện lỗi theo `errors[].field` hoặc `detail` |
| 404 | `NOT_FOUND` | Người gọi không thuộc nhóm `groupId`, hoặc `taskId` không tồn tại / không thuộc nhóm `groupId` | Hiện `detail` |
| 403 | `FORBIDDEN` | Người gọi thuộc nhóm nhưng không phải `LEADER` | Khóa form sửa hoặc báo không có quyền |

## 7. Phân công lại người phụ trách: `PATCH /api/groups/{groupId}/tasks/{taskId}/assignee`

**Issue:** BE #21 · FE #18 · **Use Case:** UC10 kịch bản 3a · **Màn hình:** 6.2

Chỉ Trưởng nhóm (`LEADER`) được phân công lại người phụ trách. Không có thao tác bỏ phân công.

### Gửi lên

```json
{
  "assigneeId": 4
}
```

| Trường | Bắt buộc | Quy tắc |
|---|---|---|
| `assigneeId` | Có | Số nguyên ID người dùng, không được `null`; phải tồn tại và hiện còn là thành viên của nhóm `groupId` |

### Thành công: `200 OK`

- Nếu `assigneeId` là thành viên khác với người phụ trách hiện tại: cập nhật `assignee` và `updatedAt`, trả cấu trúc **Chi tiết nhiệm vụ** (mục 2). Khi đã tích hợp #26, thao tác này phát sinh thông báo `TASK_ASSIGNED` cho `assignee` mới theo mục 1.
- Nếu `assigneeId` trùng đúng người đang phụ trách (và người đó vẫn còn thuộc nhóm): trả `200 OK` với dữ liệu giữ nguyên, không đổi `updatedAt` (để khi tích hợp #26 không sinh thông báo trùng).

### Lỗi và thứ tự kiểm tra

Thứ tự kiểm tra: `401` → lỗi body / tham số (`400 BAD_REQUEST`, `400 VALIDATION_ERROR` khi thiếu/`null` `assigneeId`) → `404` → `403` → `400 VALIDATION_ERROR` (`assigneeId` không thuộc nhóm).

| HTTP | `code` | Khi nào | Frontend hiển thị |
|---|---|---|---|
| 401 | `UNAUTHORIZED` | Thiếu token, token sai hoặc hết hạn | Xóa token, chuyển về `/login` |
| 400 | `BAD_REQUEST` | Body không phải JSON hợp lệ, hoặc `assigneeId` / `groupId` / `taskId` sai kiểu dữ liệu | Hiện `detail` |
| 400 | `VALIDATION_ERROR` | `assigneeId` thiếu, `null`, không tồn tại, hoặc không phải thành viên hiện tại của nhóm `groupId`; `errors[].field` là `"assigneeId"` | Hiện lỗi dưới ô chọn người phụ trách |
| 404 | `NOT_FOUND` | Người gọi không thuộc nhóm `groupId`, hoặc `taskId` không tồn tại / không thuộc nhóm `groupId` | Hiện `detail` |
| 403 | `FORBIDDEN` | Người gọi thuộc nhóm nhưng không phải `LEADER` | Khóa ô chọn hoặc báo không có quyền |

## 8. Cập nhật trạng thái nhiệm vụ: `PATCH /api/groups/{groupId}/tasks/{taskId}/status`

**Issue:** BE #22 · FE #19 · **Use Case:** UC11 bước 3–4 · **Màn hình:** 6.2

Cho phép **người phụ trách hiện tại** của nhiệm vụ (`assignee`, còn thuộc nhóm `groupId`) **hoặc** **Trưởng nhóm** (`LEADER`) cập nhật trạng thái.

### Gửi lên

```json
{
  "status": "DONE"
}
```

| Trường | Bắt buộc | Quy tắc |
|---|---|---|
| `status` | Có | Chuỗi bắt buộc, phải thuộc một trong ba giá trị `"TODO"`, `"IN_PROGRESS"`, `"DONE"` |

### Thành công: `200 OK`

- Nếu `status` khác trạng thái hiện tại: cập nhật `status` và `updatedAt`, trả cấu trúc **Chi tiết nhiệm vụ** (mục 2). Khi đã tích hợp #26, thao tác này phát sinh thông báo `TASK_UPDATED` cho người liên quan theo mục 1.
- Nếu `status` trùng trạng thái hiện tại: trả `200 OK` với dữ liệu giữ nguyên, không đổi `updatedAt` (để khi tích hợp #26 không sinh thông báo trùng).

### Lỗi và thứ tự kiểm tra

Thứ tự kiểm tra: `401` → lỗi body / tham số (`400 BAD_REQUEST`, `400 VALIDATION_ERROR`) → `404` → `403`.

| HTTP | `code` | Khi nào | Frontend hiển thị |
|---|---|---|---|
| 401 | `UNAUTHORIZED` | Thiếu token, token sai hoặc hết hạn | Xóa token, chuyển về `/login` |
| 400 | `BAD_REQUEST` | Body không phải JSON hợp lệ, `status` không phải kiểu chuỗi, hoặc `groupId` / `taskId` không phải số | Hiện `detail` |
| 400 | `VALIDATION_ERROR` | `status` thiếu, `null`, rỗng hoặc không thuộc `"TODO"`, `"IN_PROGRESS"`, `"DONE"`; `errors[].field` là `"status"` | Hiện lỗi dưới ô chọn trạng thái |
| 404 | `NOT_FOUND` | Người gọi không thuộc nhóm `groupId` (kể cả `assignee` cũ đã bị loại ở #14), hoặc `taskId` không tồn tại / không thuộc nhóm `groupId` | Hiện `detail` |
| 403 | `FORBIDDEN` | Người gọi là `MEMBER` nhưng không phải `assignee` của nhiệm vụ | Khóa ô trạng thái hoặc báo không có quyền |

## 9. Luồng sử dụng phía frontend và phạm vi Milestone 1

### Luồng màn hình

1. **Danh sách nhiệm vụ nhóm (màn hình 6.1 — `/groups/[groupId]/tasks`):**
   - Gọi `GET /api/groups/{groupId}/tasks?q=...&status=...&assigneeId=...&page=...&size=20`.
   - Hiển thị tổng số nhiệm vụ theo `totalItems` và bảng danh sách (`title`, `assignee.fullName`, nhãn `status`, `dueDate`, nút `"Chi tiết"` dẫn tới `/groups/[groupId]/tasks/[taskId]`).
   - Chỉ hiển thị nút `"+ Tạo nhiệm vụ"` khi người dùng hiện tại có vai trò `"LEADER"` trong nhóm (`myRole === "LEADER"` từ `GET /api/groups/{groupId}`).
2. **Modal tạo nhiệm vụ mới (màn hình 6.3 — mở trên `/groups/[groupId]/tasks`):**
   - Tải danh sách thành viên hiện tại của nhóm (từ API thành viên nhóm #14) để chọn `assigneeId`.
   - Gửi `POST /api/groups/{groupId}/tasks`. Thành công (`201`) đóng modal và làm mới danh sách nhiệm vụ; gặp `400 VALIDATION_ERROR` thì hiển thị thông báo dưới đúng trường theo `errors[].field`.
3. **Chi tiết và cập nhật nhiệm vụ (màn hình 6.2 — `/groups/[groupId]/tasks/[taskId]`):**
   - Gọi `GET /api/groups/{groupId}/tasks/{taskId}` để hiển thị thông tin nhiệm vụ ở cột trái.
   - Bật/khóa các trường chỉnh sửa dựa trên vai trò của người xem:
     - **`LEADER`:** sửa được `title`, `description`, `dueDate` (gửi `PATCH .../tasks/{taskId}` khi có thay đổi), đổi `assignee` (`PATCH .../tasks/{taskId}/assignee` khi đổi người phụ trách) và đổi `status` (`PATCH .../tasks/{taskId}/status` khi đổi trạng thái).
     - **`MEMBER` là `assignee` hiện tại (`currentUser.id === task.assignee.id`):** các trường thông tin chỉ đọc, mở ô `"Trạng thái hiện tại"` để cập nhật qua `PATCH .../tasks/{taskId}/status`.
     - **`MEMBER` khác:** toàn bộ thông tin nhiệm vụ ở chế độ chỉ đọc.
   - Khối **"Thảo luận nhiệm vụ"** ở cột phải màn hình 6.2 sử dụng API luồng thảo luận của #24 (`docs/api/threads.md` với `targetType: "TASK"`, `targetId: taskId`), và nút **"AI tóm tắt"** sử dụng API tóm tắt của #25 (`docs/api/ai.md` với `sourceType: "THREAD"`, `targetType: "TASK"`, `targetId: taskId`).

### Ngoài phạm vi Milestone 1 (không có trong hợp đồng này)

- Xóa nhiệm vụ và gán nhiều người phụ trách cho cùng một nhiệm vụ.
- API nhiệm vụ trả `id` số nguyên; hợp đồng này không cung cấp mã hiển thị `TASK-CNPM-01` như trên prototype 6.2.
- Biểu tượng đính kèm tệp trong ô nhập thảo luận nhiệm vụ ở prototype 6.2 (theo phạm vi đã chốt tại #24).
- Gửi email thông báo nhiệm vụ (#34) và thông báo đẩy trình duyệt (#39) — thuộc Milestone 3 (`[N]`).
