# Hợp đồng API: nhóm làm việc

> **Hiệu lực:** khi được merge vào `main`. Muốn thay đổi thì mở pull request theo mục 8 của [conventions.md](conventions.md).
> **Issue:** #11 Tạo nhóm và xem danh sách nhóm đã tham gia. **Use Case:** UC03. **Màn hình prototype:** 2.1 Danh sách nhóm của tôi, 2.2 Modal tạo nhóm mới, 2.5 Tổng quan nhóm.
> Các quy ước chung (định dạng lỗi, cách gửi token, quyền theo nhóm) nằm ở [conventions.md](conventions.md).

| API | Mục đích | Cần đăng nhập |
|---|---|---|
| `POST /api/groups` | Tạo nhóm mới, người tạo thành Trưởng nhóm | Có |
| `GET /api/groups` | Danh sách nhóm mình đang tham gia | Có |
| `GET /api/groups/{groupId}` | Chi tiết một nhóm mình đang tham gia | Có |

Mời thành viên, tham gia nhóm qua lời mời, sửa thông tin nhóm và danh sách thành viên thuộc các issue sau (UC04, UC05) và sẽ được thêm vào file này.

## 1. Dữ liệu một nhóm

Cả ba API trả nhóm theo cùng một dạng. Dữ liệu được nhìn từ phía người gọi: `myRole` là vai trò của **chính người gọi** trong nhóm.

```json
{
  "id": 1,
  "name": "Đồ án Công nghệ phần mềm",
  "description": "Xây dựng ứng dụng quản lý tiến độ và phân công công việc.",
  "myRole": "LEADER",
  "memberCount": 5,
  "createdAt": "2026-11-28T08:30:00Z"
}
```

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `id` | số | Id nhóm, dùng cho các đường dẫn `/api/groups/{groupId}/...` |
| `name` | chuỗi | Tên nhóm |
| `description` | chuỗi hoặc `null` | Mô tả nhóm; `null` khi không có mô tả |
| `myRole` | `"LEADER"` hoặc `"MEMBER"` | Vai trò của người gọi: Trưởng nhóm hoặc thành viên. Màn 2.1 hiện nhãn "Trưởng nhóm" hoặc "Thành viên" theo trường này |
| `memberCount` | số | Số thành viên hiện có của nhóm, kể cả người gọi |
| `createdAt` | chuỗi thời điểm UTC | Thời điểm tạo nhóm |

## 2. Tạo nhóm: `POST /api/groups`

### Gửi lên

```json
{
  "name": "Đồ án Công nghệ phần mềm",
  "description": "Xây dựng ứng dụng quản lý tiến độ và phân công công việc."
}
```

| Trường | Bắt buộc | Quy tắc |
|---|---|---|
| `name` | Có | Không được chỉ có khoảng trắng; tối đa 100 ký tự. Backend bỏ khoảng trắng ở hai đầu |
| `description` | Không | Tối đa 500 ký tự. Backend bỏ khoảng trắng ở hai đầu; bỏ trống, gửi `""` hoặc chỉ có khoảng trắng thì lưu là `null` |

Frontend nên kiểm tra trước các quy tắc này để báo lỗi ngay trên modal, nhưng backend vẫn kiểm tra lại và là bên quyết định cuối cùng.

### Thành công: `201 Created`

Trả về nhóm vừa tạo theo dạng ở mục 1, với `myRole` là `"LEADER"` và `memberCount` là `1`. Nhóm và quyền Trưởng nhóm của người tạo được lưu cùng lúc (UC03 bước 5): không có trường hợp nhóm đã tạo mà chưa có Trưởng nhóm.

### Lỗi

| HTTP | `code` | Khi nào | Frontend hiển thị |
|---|---|---|---|
| 400 | `VALIDATION_ERROR` | Tên trống, tên hoặc mô tả quá dài (UC03 kịch bản 4a) | Lỗi trong `errors` dưới đúng ô nhập (`name` hoặc `description`) |
| 401 | `UNAUTHORIZED` | Thiếu token, token sai, hết hạn, hoặc tài khoản không còn tồn tại | Chuyển về trang Đăng nhập |

Ví dụ lỗi `400`:

```json
{
  "type": "about:blank",
  "title": "Bad Request",
  "status": 400,
  "detail": "Dữ liệu không hợp lệ",
  "instance": "/api/groups",
  "code": "VALIDATION_ERROR",
  "timestamp": "2026-11-28T08:30:00Z",
  "errors": [
    { "field": "name", "message": "Tên nhóm không được để trống" }
  ]
}
```

## 3. Danh sách nhóm của tôi: `GET /api/groups`

Gửi kèm header `Authorization: Bearer <accessToken>`, không có body.

### Thành công: `200 OK`

Trả **mảng** các nhóm theo dạng ở mục 1 (danh sách ngắn, không phân trang, theo mục 7 của [conventions.md](conventions.md)).

- Chỉ có các nhóm người gọi đang tham gia (QĐ02), với bất kỳ vai trò nào.
- Nhóm tham gia gần nhất đứng đầu; nhóm vừa tạo cũng tính là vừa tham gia.
- Chưa tham gia nhóm nào thì trả mảng rỗng `[]`, không phải lỗi.

```json
[
  {
    "id": 3,
    "name": "Dự án Ứng dụng di động",
    "description": "Nghiên cứu và thiết kế giao diện ứng dụng di động đa nền tảng.",
    "myRole": "MEMBER",
    "memberCount": 6,
    "createdAt": "2026-11-20T02:15:00Z"
  },
  {
    "id": 1,
    "name": "Đồ án Công nghệ phần mềm",
    "description": null,
    "myRole": "LEADER",
    "memberCount": 5,
    "createdAt": "2026-11-13T08:30:00Z"
  }
]
```

### Lỗi

| HTTP | `code` | Khi nào |
|---|---|---|
| 401 | `UNAUTHORIZED` | Thiếu token, token sai hoặc hết hạn |

## 4. Chi tiết nhóm: `GET /api/groups/{groupId}`

Gửi kèm header `Authorization: Bearer <accessToken>`, không có body.

### Thành công: `200 OK`

Trả nhóm theo dạng ở mục 1.

### Lỗi

| HTTP | `code` | Khi nào | Frontend hiển thị |
|---|---|---|---|
| 400 | `BAD_REQUEST` | `groupId` không phải số | Trang "Không tìm thấy nhóm" |
| 401 | `UNAUTHORIZED` | Thiếu token, token sai hoặc hết hạn | Chuyển về trang Đăng nhập |
| 404 | `NOT_FOUND` | Nhóm không tồn tại, **hoặc** người gọi không thuộc nhóm | Trang "Không tìm thấy nhóm", kèm nút quay lại "Nhóm của tôi" |

Người ngoài nhóm nhận đúng response như khi nhóm không tồn tại (`detail`: "Không tìm thấy nhóm"), theo mục 6 của [conventions.md](conventions.md), nên không dò được nhóm nào có tồn tại.

## 5. Luồng sử dụng phía frontend

1. **Nhóm của tôi (màn hình 2.1):** gọi `GET /api/groups`.
   - Mỗi phần tử là một thẻ nhóm: `name`, `description`, nhãn vai trò theo `myRole`, "`memberCount` thành viên".
   - Mảng rỗng: hiện trạng thái trống kèm nút "Tạo nhóm".
   - Ô tìm kiếm theo tên lọc ngay trên danh sách đã tải, không gọi lại backend.
2. **Tạo nhóm mới (màn hình 2.2):** gọi `POST /api/groups`.
   - `201`: đóng modal, thêm nhóm vào đầu danh sách (hoặc gọi lại `GET /api/groups`), rồi mở trang tổng quan của nhóm vừa tạo theo `id` (UC03 bước 6).
   - `400`: hiện lỗi dưới ô "Tên nhóm" hoặc "Mô tả nhóm" theo `errors[].field`, giữ nguyên dữ liệu đã nhập.
   - Nút "Hủy" chỉ đóng modal, không gọi API (UC03 kịch bản 3a).
3. **Tổng quan nhóm (màn hình 2.5):** gọi `GET /api/groups/{groupId}` để lấy tên, mô tả, vai trò và số thành viên.
   - Chỉ hiện nút "Chỉnh sửa thông tin nhóm" khi `myRole` là `"LEADER"`. Đây chỉ là để giao diện gọn; backend vẫn tự kiểm tra quyền ở API sửa nhóm.
   - `404`: hiện trang "Không tìm thấy nhóm".
