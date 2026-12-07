# Hợp đồng API: nhóm làm việc

> **Hiệu lực:** khi được merge vào `main`. Muốn thay đổi thì mở pull request theo mục 8 của [conventions.md](conventions.md).
> **Issue:** #11 Tạo nhóm và xem danh sách nhóm đã tham gia, #13 Mời thành viên, chấp nhận hoặc từ chối lời mời, #14 Xem danh sách và loại bỏ thành viên. **Use Case:** UC03, UC04 (bước 2 đến 5, kịch bản 3b), UC05. **Màn hình prototype:** 2.1 Danh sách nhóm của tôi, 2.2 Modal tạo nhóm mới, 2.3 Lời mời tham gia nhóm, 2.4 Mời tham gia nhóm, 2.5 Tổng quan nhóm, 2.7 Danh sách thành viên nhóm.
> Các quy ước chung (định dạng lỗi, cách gửi token, quyền theo nhóm) nằm ở [conventions.md](conventions.md).

| API | Mục đích | Cần đăng nhập |
|---|---|---|
| `POST /api/groups` | Tạo nhóm mới, người tạo thành Trưởng nhóm | Có |
| `GET /api/groups` | Danh sách nhóm mình đang tham gia | Có |
| `GET /api/groups/{groupId}` | Chi tiết một nhóm mình đang tham gia | Có |
| `GET /api/groups/{groupId}/members` | Danh sách thành viên của nhóm | Có |
| `DELETE /api/groups/{groupId}/members/{userId}` | Trưởng nhóm loại bỏ một thành viên | Có |
| `POST /api/groups/{groupId}/invitations` | Trưởng nhóm mời một người vào nhóm bằng email | Có |
| `GET /api/invitations` | Danh sách lời mời đang chờ của mình | Có |
| `POST /api/invitations/{invitationId}/accept` | Chấp nhận lời mời và vào nhóm | Có |
| `POST /api/invitations/{invitationId}/decline` | Từ chối lời mời | Có |

Sửa thông tin nhóm và đổi vai trò (#15), gửi email lời mời (#34), hạn và thu hồi lời mời (#35) thuộc các issue sau và sẽ được thêm vào file này.

## 1. Dữ liệu một nhóm

Tạo nhóm, danh sách nhóm, chi tiết nhóm và chấp nhận lời mời (mục 9) đều trả nhóm theo cùng một dạng. Dữ liệu được nhìn từ phía người gọi: `myRole` là vai trò của **chính người gọi** trong nhóm.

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

## 5. Danh sách thành viên: `GET /api/groups/{groupId}/members`

Gửi kèm header `Authorization: Bearer <accessToken>`, không có body. **Mọi thành viên** của nhóm đều xem được, không chỉ Trưởng nhóm.

### Thành công: `200 OK`

Trả **mảng** thành viên (danh sách ngắn, không phân trang, theo mục 7 của [conventions.md](conventions.md)).

```json
[
  {
    "userId": 1,
    "fullName": "Nguyễn Minh Tuấn",
    "email": "tuan.nguyen@example.com",
    "role": "LEADER",
    "joinedAt": "2026-11-28T08:30:00Z"
  },
  {
    "userId": 4,
    "fullName": "Trần Hoàng Nam",
    "email": "nam.tran@example.com",
    "role": "MEMBER",
    "joinedAt": "2026-11-29T02:15:00Z"
  }
]
```

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `userId` | số | Id tài khoản của thành viên; dùng làm `{userId}` khi loại bỏ (mục 6) |
| `fullName` | chuỗi | Họ tên |
| `email` | chuỗi | Email tài khoản |
| `role` | `"LEADER"` hoặc `"MEMBER"` | Vai trò **của thành viên này** trong nhóm (khác `myRole` ở mục 1 là vai trò của người gọi) |
| `joinedAt` | chuỗi thời điểm UTC | Thời điểm vào nhóm |

- Thứ tự: Trưởng nhóm đứng đầu, sau đó theo `joinedAt`, người vào trước đứng trước.
- Danh sách luôn có ít nhất một phần tử (Trưởng nhóm), vì người gọi phải là thành viên.

### Lỗi

| HTTP | `code` | Khi nào | Frontend hiển thị |
|---|---|---|---|
| 400 | `BAD_REQUEST` | `groupId` không phải số | Trang "Không tìm thấy nhóm" |
| 401 | `UNAUTHORIZED` | Thiếu token, token sai hoặc hết hạn | Chuyển về trang Đăng nhập |
| 404 | `NOT_FOUND` | Nhóm không tồn tại, **hoặc** người gọi không thuộc nhóm (kể cả vừa bị loại) | Trang "Không tìm thấy nhóm", kèm nút quay lại "Nhóm của tôi" |

## 6. Loại bỏ thành viên: `DELETE /api/groups/{groupId}/members/{userId}`

Chỉ **Trưởng nhóm** được gọi (UC04 kịch bản 3b). `{userId}` là người bị loại, lấy từ `userId` ở mục 5. Gửi kèm header `Authorization: Bearer <accessToken>`, không có body.

### Thành công: `204 No Content`

Không có body. Người bị loại mất quyền truy cập nhóm **ngay ở request kế tiếp**, dù token của họ còn hạn: mọi API dưới `/api/groups/{groupId}/...` trả `404` cho họ, và nhóm không còn trong `GET /api/groups` của họ. `memberCount` của nhóm giảm 1.

Nhiệm vụ và cuộc họp mà người bị loại đã tạo hoặc đang phụ trách **được giữ nguyên**. Trưởng nhóm giao lại nhiệm vụ cho người khác bằng API phân công lại trong [tasks.md](tasks.md).

### Lỗi

Thứ tự kiểm tra: người gọi có thuộc nhóm không (`404`), có phải Trưởng nhóm không (`403`), rồi mới đến người bị loại (`404`, `409`).

| HTTP | `code` | Khi nào | Frontend hiển thị |
|---|---|---|---|
| 400 | `BAD_REQUEST` | `groupId` hoặc `userId` không phải số | Thông báo lỗi chung |
| 401 | `UNAUTHORIZED` | Thiếu token, token sai hoặc hết hạn | Chuyển về trang Đăng nhập |
| 403 | `FORBIDDEN` | Người gọi thuộc nhóm nhưng không phải Trưởng nhóm | `detail` |
| 404 | `NOT_FOUND` | Nhóm không tồn tại hoặc người gọi không thuộc nhóm (`detail`: "Không tìm thấy nhóm") | Trang "Không tìm thấy nhóm" |
| 404 | `NOT_FOUND` | `userId` không phải thành viên hiện tại của nhóm: không tồn tại, thuộc nhóm khác, hoặc vừa bị loại (`detail`: "Không tìm thấy thành viên") | `detail`, rồi tải lại danh sách thành viên |
| 409 | `CANNOT_REMOVE_LEADER` | Người bị loại là Trưởng nhóm, kể cả Trưởng nhóm tự loại chính mình. Nhóm luôn còn Trưởng nhóm | `detail`: "Không thể loại bỏ Trưởng nhóm khỏi nhóm" |

Hai trường hợp `404` phân biệt bằng `detail`. Bấm "Xóa khỏi nhóm" hai lần liên tiếp thì lần sau nhận `404` "Không tìm thấy thành viên", không làm hỏng dữ liệu.

## 7. Gửi lời mời: `POST /api/groups/{groupId}/invitations`

Chỉ **Trưởng nhóm** được gọi (UC04 bước 3 đến 5). Lời mời chỉ hiện trong ứng dụng, ở màn hình "Lời mời tham gia" của người được mời (mục 8). Gửi email lời mời thuộc #34.

### Gửi lên

```json
{
  "email": "nam.tran@example.com"
}
```

| Trường | Bắt buộc | Quy tắc |
|---|---|---|
| `email` | Có | Đúng định dạng email, tối đa 255 ký tự, và phải là email của một tài khoản **đã đăng ký**. Backend bỏ khoảng trắng ở hai đầu và không phân biệt chữ hoa, chữ thường, như khi đăng nhập |

Người được mời luôn vào nhóm với vai trò `MEMBER`. Đổi vai trò sau khi vào nhóm thuộc #15.

### Thành công: `201 Created`

```json
{
  "id": 12,
  "groupId": 1,
  "inviteeEmail": "nam.tran@example.com",
  "status": "PENDING",
  "sentAt": "2026-12-06T07:32:00Z"
}
```

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `id` | số | Id lời mời |
| `groupId` | số | Nhóm được mời vào |
| `inviteeEmail` | chuỗi | Email người được mời, đã đổi về chữ thường |
| `status` | `"PENDING"` | Lời mời mới luôn ở trạng thái đang chờ |
| `sentAt` | chuỗi thời điểm UTC | Thời điểm gửi lời mời |

Response không có họ tên người được mời, để API này không dùng được để tra họ tên của chủ một email.

### Lỗi

Thứ tự kiểm tra: dữ liệu gửi lên (`400`), người gọi có thuộc nhóm không (`404`), có phải Trưởng nhóm không (`403`), rồi mới đến người được mời (`400` chưa có tài khoản, `409`). Vì vậy chỉ Trưởng nhóm của nhóm mới biết được một email đã đăng ký hay chưa.

| HTTP | `code` | Khi nào | Frontend hiển thị |
|---|---|---|---|
| 400 | `VALIDATION_ERROR` | Email trống, sai định dạng, quá 255 ký tự, hoặc chưa đăng ký tài khoản (UC04 bước 4) | Lỗi trong `errors` dưới ô "Địa chỉ Email" |
| 400 | `BAD_REQUEST` | `groupId` không phải số, hoặc body không phải JSON hợp lệ | Thông báo lỗi chung |
| 401 | `UNAUTHORIZED` | Thiếu token, token sai hoặc hết hạn | Chuyển về trang Đăng nhập |
| 403 | `FORBIDDEN` | Người gọi thuộc nhóm nhưng không phải Trưởng nhóm (UC04 kịch bản 4a) | `detail` |
| 404 | `NOT_FOUND` | Nhóm không tồn tại, **hoặc** người gọi không thuộc nhóm (`detail`: "Không tìm thấy nhóm") | Trang "Không tìm thấy nhóm" |
| 409 | `ALREADY_MEMBER` | Người được mời đã là thành viên của nhóm, kể cả Trưởng nhóm tự mời mình | `detail` dưới ô "Địa chỉ Email" |
| 409 | `INVITATION_ALREADY_PENDING` | Người được mời đang có một lời mời chờ xác nhận trong nhóm này | `detail` dưới ô "Địa chỉ Email" |

Người đã từ chối lời mời, hoặc đã bị loại khỏi nhóm, được mời lại bình thường.

Ví dụ lỗi `400` khi email chưa đăng ký tài khoản:

```json
{
  "type": "about:blank",
  "title": "Bad Request",
  "status": 400,
  "detail": "Dữ liệu không hợp lệ",
  "instance": "/api/groups/1/invitations",
  "code": "VALIDATION_ERROR",
  "timestamp": "2026-12-06T07:32:00Z",
  "errors": [
    { "field": "email", "message": "Email này chưa đăng ký tài khoản" }
  ]
}
```

## 8. Lời mời của tôi: `GET /api/invitations`

Gửi kèm header `Authorization: Bearer <accessToken>`, không có body.

### Thành công: `200 OK`

Trả **mảng** các lời mời **đang chờ** gửi tới email tài khoản của người gọi (danh sách ngắn, không phân trang, theo mục 7 của [conventions.md](conventions.md)).

- Lời mời mới nhất đứng đầu.
- Lời mời đã chấp nhận hoặc đã từ chối không có trong danh sách.
- Không có lời mời nào thì trả mảng rỗng `[]`, không phải lỗi.

```json
[
  {
    "id": 12,
    "group": {
      "id": 1,
      "name": "Đồ án Công nghệ phần mềm",
      "description": "Không gian làm việc môn học SE104"
    },
    "inviter": {
      "id": 4,
      "fullName": "Trần Hoàng Nam"
    },
    "sentAt": "2026-12-06T07:32:00Z"
  }
]
```

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `id` | số | Id lời mời, dùng cho các đường dẫn `/api/invitations/{invitationId}/...` |
| `group` | `{ id: number, name: string, description: string \| null }` | Nhóm được mời vào; `description` là `null` khi nhóm không có mô tả |
| `inviter` | `{ id: number, fullName: string }` | Người gửi lời mời, là Trưởng nhóm tại thời điểm gửi |
| `sentAt` | chuỗi thời điểm UTC | Thời điểm gửi lời mời |

Hạn xác nhận ("Hạn xác nhận: 3 ngày" trên màn 2.3) chưa có; thuộc #35.

### Lỗi

| HTTP | `code` | Khi nào |
|---|---|---|
| 401 | `UNAUTHORIZED` | Thiếu token, token sai, hết hạn, hoặc tài khoản không còn tồn tại |

## 9. Chấp nhận lời mời: `POST /api/invitations/{invitationId}/accept`

Gửi kèm header `Authorization: Bearer <accessToken>`, không có body. Chỉ người được mời, tức tài khoản có email trùng email được mời, chấp nhận được.

### Thành công: `200 OK`

Người gọi được thêm vào nhóm với vai trò `MEMBER` và lời mời chuyển sang `ACCEPTED`, cả hai trong cùng một giao dịch (UC05 bước 5): không có trường hợp lời mời đã chấp nhận mà người gọi chưa vào nhóm.

Trả nhóm theo dạng ở mục 1, với `myRole` là `"MEMBER"`, để frontend mở trang tổng quan nhóm theo `id`. Từ request kế tiếp, nhóm có trong `GET /api/groups` của người gọi và người gọi dùng được các API của nhóm.

### Lỗi

Thứ tự kiểm tra: lời mời có phải của người gọi không (`404`), rồi lời mời còn đang chờ không (`409`).

| HTTP | `code` | Khi nào | Frontend hiển thị |
|---|---|---|---|
| 400 | `BAD_REQUEST` | `invitationId` không phải số | Thông báo lỗi chung |
| 401 | `UNAUTHORIZED` | Thiếu token, token sai, hết hạn, hoặc tài khoản không còn tồn tại | Chuyển về trang Đăng nhập |
| 404 | `NOT_FOUND` | Lời mời không tồn tại, **hoặc** không gửi tới email của người gọi (UC05 kịch bản 2a) (`detail`: "Không tìm thấy lời mời") | `detail`, rồi tải lại danh sách lời mời |
| 409 | `INVITATION_NOT_PENDING` | Lời mời đã được chấp nhận hoặc từ chối trước đó | `detail`, rồi tải lại danh sách lời mời |
| 409 | `ALREADY_MEMBER` | Người gọi đã là thành viên của nhóm. Luồng bình thường không xảy ra, vì không mời được người đã là thành viên | `detail`, rồi tải lại danh sách lời mời |

Người không phải người được mời nhận đúng response như khi lời mời không tồn tại, nên không dò được lời mời nào có tồn tại. Bấm "Tham gia nhóm" hai lần liên tiếp thì lần sau nhận `409` `INVITATION_NOT_PENDING`, và người gọi chỉ có một tư cách thành viên trong nhóm.

## 10. Từ chối lời mời: `POST /api/invitations/{invitationId}/decline`

Gửi kèm header `Authorization: Bearer <accessToken>`, không có body.

### Thành công: `204 No Content`

Không có body. Lời mời chuyển sang `DECLINED`, người gọi không vào nhóm (UC05 kịch bản 4a). Trưởng nhóm vẫn mời lại người này được.

### Lỗi

Như mục 9, trừ `ALREADY_MEMBER`.

## 11. Mã lỗi riêng của phân hệ nhóm

| `code` | HTTP | Ý nghĩa |
|---|---|---|
| `CANNOT_REMOVE_LEADER` | 409 | Không loại bỏ được người có vai trò Trưởng nhóm |
| `ALREADY_MEMBER` | 409 | Người được mời, hoặc người chấp nhận lời mời, đã là thành viên của nhóm |
| `INVITATION_ALREADY_PENDING` | 409 | Email này đang có một lời mời chờ xác nhận trong nhóm |
| `INVITATION_NOT_PENDING` | 409 | Lời mời không còn ở trạng thái chờ, nên không chấp nhận hay từ chối được nữa |

## 12. Luồng sử dụng phía frontend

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
4. **Danh sách thành viên (màn hình 2.7):** gọi `GET /api/groups/{groupId}/members`, và `GET /api/groups/{groupId}` để biết `myRole` của mình.
   - Mỗi phần tử là một dòng: chữ cái đầu của `fullName` làm ảnh đại diện, `fullName`, `email`, nhãn vai trò theo `role`. Dòng có `userId` trùng `id` của `GET /api/users/me` thì gắn nhãn "Bạn".
   - "Hiển thị N trên M thành viên" và ô "Tìm theo tên hoặc email" lọc ngay trên danh sách đã tải, không gọi lại backend.
   - Nút "Xóa khỏi nhóm" chỉ hiện khi `myRole` là `"LEADER"` và dòng đó có `role` là `"MEMBER"`. Dòng Trưởng nhóm hiện "Chính bạn (Mặc định)" hoặc để trống. Nút "Đổi vai trò" thuộc #15.
   - Bấm "Xóa khỏi nhóm": hỏi xác nhận, rồi gọi `DELETE /api/groups/{groupId}/members/{userId}`. `204`: bỏ dòng đó khỏi danh sách. `404` "Không tìm thấy thành viên": hiện `detail` và gọi lại `GET .../members`. `403` hoặc `409`: hiện `detail`.
   - Trạng thái trực tuyến (chấm xanh trên ảnh đại diện) chưa có trong API.
5. **Mời thành viên (màn hình 2.4):** Trưởng nhóm nhập email rồi bấm "Gửi lời mời", gọi `POST /api/groups/{groupId}/invitations`.
   - Chỉ hiện nút "Mời thành viên" khi `myRole` là `"LEADER"`; backend vẫn tự kiểm tra quyền.
   - `201`: đóng modal, báo đã gửi lời mời tới `inviteeEmail`.
   - `400` `VALIDATION_ERROR`: hiện `errors[].message` dưới ô "Địa chỉ Email". `409`: hiện `detail` dưới ô đó. Cả hai trường hợp giữ nguyên email đã nhập.
   - Dòng "Lời mời sẽ được gửi đến email này" trên modal chỉ đúng khi có #34. Hiện tại người được mời thấy lời mời khi đăng nhập vào ứng dụng.
   - Nút "Hủy" chỉ đóng modal, không gọi API.
6. **Lời mời tham gia (màn hình 2.3):** gọi `GET /api/invitations`.
   - Mỗi phần tử là một thẻ lời mời: tên nhóm `group.name`, "Mô tả mục tiêu" là `group.description` (ẩn khi `null`), "Người gửi lời mời" là `inviter.fullName`, "Ngày gửi lời mời" là `sentAt` đổi sang giờ Việt Nam.
   - Mảng rỗng: hiện trạng thái trống.
   - "Tham gia nhóm": gọi `POST /api/invitations/{id}/accept`. `200`: mở trang tổng quan nhóm theo `id` trong response (UC05 bước 5).
   - "Từ chối": gọi `POST /api/invitations/{id}/decline`. `204`: bỏ thẻ đó khỏi danh sách.
   - `404` hoặc `409`: hiện `detail`, rồi gọi lại `GET /api/invitations`.
