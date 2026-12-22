# Hợp đồng API: nhóm làm việc

> **Hiệu lực:** khi được merge vào `main`. Muốn thay đổi thì mở pull request theo mục 8 của [conventions.md](conventions.md).
> **Issue:** #11 Tạo nhóm và xem danh sách nhóm đã tham gia, #13 Mời thành viên, chấp nhận hoặc từ chối lời mời, #14 Xem danh sách và loại bỏ thành viên, #15 Sửa thông tin nhóm và đổi vai trò, #35 Lời mời có thời hạn và thu hồi lời mời. **Use Case:** UC03, UC04 (bước 2 đến 5, kịch bản 3a, 3b, 3c), UC05 (kể cả kịch bản 2a). **Màn hình prototype:** 2.1 Danh sách nhóm của tôi, 2.2 Modal tạo nhóm mới, 2.3 Lời mời tham gia nhóm, 2.4 Mời tham gia nhóm, 2.5 Tổng quan nhóm, 2.6 Cài đặt và quản lý nhóm, 2.7 Danh sách thành viên nhóm.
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
| `PATCH /api/groups/{groupId}` | Trưởng nhóm sửa tên, mô tả nhóm | Có |
| `PATCH /api/groups/{groupId}/members/{userId}` | Trưởng nhóm đổi vai trò thành viên (chuyển quyền Trưởng nhóm) | Có |
| `GET /api/groups/{groupId}/invitations` | Trưởng nhóm xem các lời mời đang chờ của nhóm | Có |
| `POST /api/groups/{groupId}/invitations/{invitationId}/revoke` | Trưởng nhóm thu hồi một lời mời đang chờ | Có |

Gửi email lời mời (#34) thuộc issue sau và sẽ được thêm vào file này.

**Hạn xác nhận (#35):** mỗi lời mời hết hạn sau một khoảng thời gian tính từ lúc gửi, do backend cấu hình (biến `INVITATION_TTL`, mặc định 7 ngày). Đúng thời điểm `expiresAt` là đã hết hạn. Lời mời hết hạn không còn trong các danh sách lời mời, và không chấp nhận, từ chối hay thu hồi được nữa (mã `INVITATION_EXPIRED`). Trưởng nhóm muốn mời lại thì gửi lời mời mới.

## 1. Dữ liệu một nhóm

Tạo nhóm, danh sách nhóm, chi tiết nhóm, chấp nhận lời mời (mục 9) và sửa nhóm (mục 11) đều trả nhóm theo cùng một dạng. Dữ liệu được nhìn từ phía người gọi: `myRole` là vai trò của **chính người gọi** trong nhóm.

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

Người được mời luôn vào nhóm với vai trò `MEMBER`. Đổi vai trò sau khi vào nhóm ở mục 12.

### Thành công: `201 Created`

```json
{
  "id": 12,
  "groupId": 1,
  "inviteeEmail": "nam.tran@example.com",
  "status": "PENDING",
  "sentAt": "2026-12-06T07:32:00Z",
  "expiresAt": "2026-12-13T07:32:00Z"
}
```

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `id` | số | Id lời mời |
| `groupId` | số | Nhóm được mời vào |
| `inviteeEmail` | chuỗi | Email người được mời, đã đổi về chữ thường |
| `status` | `"PENDING"` | Lời mời mới luôn ở trạng thái đang chờ |
| `sentAt` | chuỗi thời điểm UTC | Thời điểm gửi lời mời |
| `expiresAt` | chuỗi thời điểm UTC | Hạn xác nhận: từ thời điểm này lời mời hết hạn (#35) |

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

Người đã từ chối lời mời, có lời mời đã hết hạn hoặc đã bị thu hồi, hoặc đã bị loại khỏi nhóm, được mời lại bình thường.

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
- Lời mời đã chấp nhận, đã từ chối, đã bị thu hồi hoặc đã hết hạn không có trong danh sách.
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
    "sentAt": "2026-12-06T07:32:00Z",
    "expiresAt": "2026-12-13T07:32:00Z"
  }
]
```

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `id` | số | Id lời mời, dùng cho các đường dẫn `/api/invitations/{invitationId}/...` |
| `group` | `{ id: number, name: string, description: string \| null }` | Nhóm được mời vào; `description` là `null` khi nhóm không có mô tả |
| `inviter` | `{ id: number, fullName: string }` | Người gửi lời mời, là Trưởng nhóm tại thời điểm gửi |
| `sentAt` | chuỗi thời điểm UTC | Thời điểm gửi lời mời |
| `expiresAt` | chuỗi thời điểm UTC | Hạn xác nhận (#35). Frontend tính thời gian còn lại để hiện "Hạn xác nhận: 3 ngày" trên màn 2.3 |

`inviter` vẫn là người đã gửi lời mời, kể cả khi người đó không còn là Trưởng nhóm hay đã rời nhóm: lời mời vẫn còn hiệu lực.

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

Thứ tự kiểm tra: lời mời có phải của người gọi không (`404`), lời mời còn đang chờ không (`409` `INVITATION_NOT_PENDING`), rồi lời mời còn hạn không (`409` `INVITATION_EXPIRED`).

| HTTP | `code` | Khi nào | Frontend hiển thị |
|---|---|---|---|
| 400 | `BAD_REQUEST` | `invitationId` không phải số | Thông báo lỗi chung |
| 401 | `UNAUTHORIZED` | Thiếu token, token sai, hết hạn, hoặc tài khoản không còn tồn tại | Chuyển về trang Đăng nhập |
| 404 | `NOT_FOUND` | Lời mời không tồn tại, **hoặc** không gửi tới email của người gọi (UC05 kịch bản 2a) (`detail`: "Không tìm thấy lời mời") | `detail`, rồi tải lại danh sách lời mời |
| 409 | `INVITATION_NOT_PENDING` | Lời mời đã được chấp nhận, từ chối hoặc đã bị Trưởng nhóm thu hồi (UC05 kịch bản 2a) | `detail`, rồi tải lại danh sách lời mời |
| 409 | `INVITATION_EXPIRED` | Lời mời đã hết hạn (UC05 kịch bản 2a). Backend chuyển lời mời sang `EXPIRED`; gọi lại thì nhận `INVITATION_NOT_PENDING` | `detail`, rồi tải lại danh sách lời mời |
| 409 | `ALREADY_MEMBER` | Người gọi đã là thành viên của nhóm. Luồng bình thường không xảy ra, vì không mời được người đã là thành viên | `detail`, rồi tải lại danh sách lời mời |

Người không phải người được mời nhận đúng response như khi lời mời không tồn tại, nên không dò được lời mời nào có tồn tại. Bấm "Tham gia nhóm" hai lần liên tiếp thì lần sau nhận `409` `INVITATION_NOT_PENDING`, và người gọi chỉ có một tư cách thành viên trong nhóm.

## 10. Từ chối lời mời: `POST /api/invitations/{invitationId}/decline`

Gửi kèm header `Authorization: Bearer <accessToken>`, không có body.

### Thành công: `204 No Content`

Không có body. Lời mời chuyển sang `DECLINED`, người gọi không vào nhóm (UC05 kịch bản 4a). Trưởng nhóm vẫn mời lại người này được.

### Lỗi

Như mục 9, trừ `ALREADY_MEMBER`.

## 11. Sửa thông tin nhóm: `PATCH /api/groups/{groupId}`

Chỉ **Trưởng nhóm** được gọi (UC04 kịch bản 3c, màn hình 2.6). Gửi kèm header `Authorization: Bearer <accessToken>`.

### Gửi lên

Chỉ cần gửi những trường muốn đổi; trường không gửi được giữ nguyên. Phải gửi ít nhất một trong hai trường.

```json
{
  "name": "Đồ án Công nghệ phần mềm",
  "description": "Xây dựng ứng dụng quản lý tiến độ và phân công công việc."
}
```

| Trường | Bắt buộc | Quy tắc |
|---|---|---|
| `name` | Không | Không gửi: giữ nguyên. Nếu gửi: phải là chuỗi, không được `null`, trống hoặc chỉ có khoảng trắng; tối đa 100 ký tự. Backend bỏ khoảng trắng ở hai đầu |
| `description` | Không | Không gửi: giữ nguyên. Gửi `null`, `""` hoặc chỉ có khoảng trắng: **xóa** mô tả (lưu `null`). Gửi chuỗi có nội dung: backend bỏ khoảng trắng ở hai đầu; tối đa 500 ký tự |

Giới hạn giống khi tạo nhóm (mục 2). Bộ đếm ký tự của ô mô tả trên màn 2.6 dùng giới hạn 500 (prototype ghi 250).

### Thành công: `200 OK`

Trả nhóm sau khi sửa theo dạng ở mục 1, với `myRole` là `"LEADER"`. Mọi thành viên thấy tên và mô tả mới ngay ở `GET /api/groups` và `GET /api/groups/{groupId}`.

Hai lần sửa cùng một nhóm gửi gần như cùng lúc, ví dụ từ hai tab, được xử lý lần lượt. Trường mà lần sau không gửi giữ giá trị lần trước vừa lưu, không bị ghi đè về giá trị cũ.

### Lỗi

Thứ tự kiểm tra: token (`401`), dữ liệu gửi lên (`400`), người gọi có thuộc nhóm không (`404`), rồi có phải Trưởng nhóm không (`403`).

| HTTP | `code` | Khi nào | Frontend hiển thị |
|---|---|---|---|
| 400 | `VALIDATION_ERROR` | Tên trống, tên hoặc mô tả quá dài: `errors[].field` là `name` hoặc `description`. Body không có trường nào, ví dụ `{}`: `errors[].field` là `null` | Lỗi dưới đúng ô nhập; lỗi có `field` là `null` thì hiện `message` chung |
| 400 | `BAD_REQUEST` | `groupId` không phải số, JSON hỏng, hoặc `name`, `description` không phải chuỗi (ví dụ `123`, `true`) | Thông báo lỗi chung |
| 401 | `UNAUTHORIZED` | Thiếu token, token sai hoặc hết hạn | Chuyển về trang Đăng nhập |
| 403 | `FORBIDDEN` | Người gọi thuộc nhóm nhưng không phải Trưởng nhóm | `detail` |
| 404 | `NOT_FOUND` | Nhóm không tồn tại hoặc người gọi không thuộc nhóm (`detail`: "Không tìm thấy nhóm") | Trang "Không tìm thấy nhóm" |

## 12. Đổi vai trò thành viên: `PATCH /api/groups/{groupId}/members/{userId}`

Chỉ **Trưởng nhóm** được gọi (UC04 kịch bản 3a, màn hình 2.6). `{userId}` là người được đổi vai trò, lấy từ `userId` ở mục 5. Gửi kèm header `Authorization: Bearer <accessToken>`.

**Mỗi nhóm luôn có đúng một Trưởng nhóm.** Vì vậy đổi vai trò chỉ có một tác dụng thật là **chuyển quyền Trưởng nhóm**: khi Trưởng nhóm đặt `"LEADER"` cho một thành viên, người đó thành Trưởng nhóm và người gọi thành thành viên thường, cùng lúc. Không có cách hạ Trưởng nhóm mà không chuyển quyền cho ai.

### Gửi lên

```json
{ "role": "LEADER" }
```

| Trường | Bắt buộc | Quy tắc |
|---|---|---|
| `role` | Có | Đúng một trong hai chuỗi `"LEADER"`, `"MEMBER"`, viết hoa |

### Thành công: `200 OK`

Trả **danh sách thành viên sau khi đổi**, cùng dạng và thứ tự với mục 5, vì chuyển quyền làm đổi hai dòng cùng lúc. Frontend thay cả bảng bằng danh sách này.

| `role` gửi lên | Người được chọn đang là | Kết quả |
|---|---|---|
| `"LEADER"` | `MEMBER` | Chuyển quyền: người đó thành `LEADER`, người gọi thành `MEMBER` |
| `"MEMBER"` | `MEMBER` | Không đổi gì |
| `"LEADER"` | `LEADER` (chính người gọi) | Không đổi gì |
| `"MEMBER"` | `LEADER` (chính người gọi) | Lỗi `409 CANNOT_DEMOTE_LEADER` |

Sau khi chuyển quyền, quyền mới có hiệu lực **ngay ở request kế tiếp**, dù token còn hạn:
- Trưởng nhóm cũ gọi các API dành cho Trưởng nhóm (sửa nhóm, loại thành viên, đổi vai trò...) nhận `403`; Trưởng nhóm mới gọi được.
- `myRole` trong `GET /api/groups` và `GET /api/groups/{groupId}` của hai người đổi theo; `memberCount` không đổi.

Hai yêu cầu chuyển quyền gửi gần như cùng lúc, ví dụ bấm nhanh cho hai người khác nhau, không tạo ra hai Trưởng nhóm: yêu cầu chạy trước thành công, yêu cầu sau nhận `403` vì lúc đó người gọi đã là thành viên thường.

### Lỗi

Thứ tự kiểm tra: token (`401`), dữ liệu gửi lên (`400`), người gọi có thuộc nhóm không (`404`), có phải Trưởng nhóm không (`403`), rồi mới đến người được đổi vai trò (`404`, `409`).

| HTTP | `code` | Khi nào | Frontend hiển thị |
|---|---|---|---|
| 400 | `VALIDATION_ERROR` | `role` thiếu, `null`, hoặc không phải `"LEADER"`, `"MEMBER"`; `errors[].field` là `role` | `errors[0].message` |
| 400 | `BAD_REQUEST` | `groupId` hoặc `userId` không phải số, hoặc JSON hỏng | Thông báo lỗi chung |
| 401 | `UNAUTHORIZED` | Thiếu token, token sai hoặc hết hạn | Chuyển về trang Đăng nhập |
| 403 | `FORBIDDEN` | Người gọi thuộc nhóm nhưng không phải Trưởng nhóm, kể cả khi vừa chuyển quyền cho người khác | `detail`, rồi gọi lại `GET /api/groups/{groupId}` để cập nhật `myRole` |
| 404 | `NOT_FOUND` | Nhóm không tồn tại hoặc người gọi không thuộc nhóm (`detail`: "Không tìm thấy nhóm") | Trang "Không tìm thấy nhóm" |
| 404 | `NOT_FOUND` | `userId` không phải thành viên hiện tại của nhóm: không tồn tại, thuộc nhóm khác, hoặc vừa bị loại (`detail`: "Không tìm thấy thành viên") | `detail`, rồi tải lại danh sách thành viên |
| 409 | `CANNOT_DEMOTE_LEADER` | Đặt `"MEMBER"` cho Trưởng nhóm, tức chính người gọi | `detail`: "Trưởng nhóm không thể tự hạ quyền. Hãy chuyển quyền Trưởng nhóm cho một thành viên khác" |

## 13. Mã lỗi riêng của phân hệ nhóm

| `code` | HTTP | Ý nghĩa |
|---|---|---|
| `CANNOT_REMOVE_LEADER` | 409 | Không loại bỏ được người có vai trò Trưởng nhóm (mục 6) |
| `ALREADY_MEMBER` | 409 | Người được mời, hoặc người chấp nhận lời mời, đã là thành viên của nhóm (mục 7, 9) |
| `INVITATION_ALREADY_PENDING` | 409 | Email này đang có một lời mời chờ xác nhận trong nhóm (mục 7) |
| `INVITATION_NOT_PENDING` | 409 | Lời mời không còn ở trạng thái chờ (đã chấp nhận, từ chối, thu hồi hoặc đã được đánh dấu hết hạn), nên không chấp nhận, từ chối hay thu hồi được nữa (mục 9, 10, 16) |
| `INVITATION_EXPIRED` | 409 | Lời mời đã hết hạn xác nhận (mục 9, 10, 16) |
| `CANNOT_DEMOTE_LEADER` | 409 | Không hạ được vai trò của Trưởng nhóm; phải chuyển quyền cho thành viên khác (mục 12) |

## 14. Luồng sử dụng phía frontend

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
   - Nút "Xóa khỏi nhóm" chỉ hiện khi `myRole` là `"LEADER"` và dòng đó có `role` là `"MEMBER"`. Dòng Trưởng nhóm hiện "Chính bạn (Mặc định)" hoặc để trống. Đổi vai trò nằm ở màn 2.6 (bước 7).
   - Bấm "Xóa khỏi nhóm": hỏi xác nhận, rồi gọi `DELETE /api/groups/{groupId}/members/{userId}`. `204`: bỏ dòng đó khỏi danh sách. `404` "Không tìm thấy thành viên": hiện `detail` và gọi lại `GET .../members`. `403` hoặc `409`: hiện `detail`.
   - Trạng thái trực tuyến (chấm xanh trên ảnh đại diện) chưa có trong API.
5. **Mời thành viên (màn hình 2.4):** Trưởng nhóm nhập email rồi bấm "Gửi lời mời", gọi `POST /api/groups/{groupId}/invitations`.
   - Chỉ hiện nút "Mời thành viên" khi `myRole` là `"LEADER"`; backend vẫn tự kiểm tra quyền.
   - `201`: đóng modal, báo đã gửi lời mời tới `inviteeEmail`.
   - `400` `VALIDATION_ERROR`: hiện `errors[].message` dưới ô "Địa chỉ Email". `409`: hiện `detail` dưới ô đó. Cả hai trường hợp giữ nguyên email đã nhập.
   - Dòng "Lời mời sẽ được gửi đến email này" trên modal chỉ đúng khi có #34. Hiện tại người được mời thấy lời mời khi đăng nhập vào ứng dụng.
   - Nút "Hủy" chỉ đóng modal, không gọi API.
6. **Lời mời tham gia (màn hình 2.3):** gọi `GET /api/invitations`.
   - Mỗi phần tử là một thẻ lời mời: tên nhóm `group.name`, "Mô tả mục tiêu" là `group.description` (ẩn khi `null`), "Người gửi lời mời" là `inviter.fullName`, "Ngày gửi lời mời" là `sentAt` đổi sang giờ Việt Nam, "Hạn xác nhận" là thời gian còn lại tới `expiresAt`.
   - Mảng rỗng: hiện trạng thái trống.
   - "Tham gia nhóm": gọi `POST /api/invitations/{id}/accept`. `200`: mở trang tổng quan nhóm theo `id` trong response (UC05 bước 5).
   - "Từ chối": gọi `POST /api/invitations/{id}/decline`. `204`: bỏ thẻ đó khỏi danh sách.
   - `404` hoặc `409` (kể cả `INVITATION_EXPIRED`): hiện `detail`, rồi gọi lại `GET /api/invitations`.
7. **Cài đặt và quản lý nhóm (màn hình 2.6):** chỉ dẫn vào trang này khi `myRole` là `"LEADER"`; backend vẫn tự kiểm tra quyền ở từng API. Gọi `GET /api/groups/{groupId}` để điền form "Thông tin nhóm", và `GET /api/groups/{groupId}/members` cho bảng "Vai trò và quyền thành viên".
   - "Lưu thay đổi": gọi `PATCH /api/groups/{groupId}` với `name` và `description`. `200`: cập nhật tên nhóm ở thanh tiêu đề và thanh bên theo dữ liệu trả về. `400 VALIDATION_ERROR`: hiện lỗi dưới ô theo `errors[].field`, giữ nguyên dữ liệu đã nhập.
   - Ô chọn vai trò chỉ có ở các dòng `MEMBER`. Chọn "Trưởng nhóm" thì hỏi xác nhận, vì người dùng sẽ mất quyền Trưởng nhóm, rồi gọi `PATCH /api/groups/{groupId}/members/{userId}` với `{"role": "LEADER"}`. `200`: người dùng giờ là thành viên thường, nên chuyển về trang Tổng quan nhóm (màn 2.5). Hủy xác nhận thì đặt lại ô chọn, không gọi API.
   - Dòng Trưởng nhóm hiện "Không thể tự hạ quyền", không có ô chọn vai trò. Nút "Loại bỏ" ở các dòng `MEMBER` gọi API ở mục 6, như bước 4.
   - "Tổng số: N thành viên" lấy từ `memberCount`. Ô "Mã nhóm" trên prototype không có trong API.
8. **Lời mời đang chờ của nhóm (#35):** prototype chưa có màn hình riêng; gợi ý đặt một bảng "Lời mời đang chờ" trên màn 2.6 hoặc 2.7, chỉ hiện khi `myRole` là `"LEADER"`. Gọi `GET /api/groups/{groupId}/invitations`.
   - Mỗi phần tử là một dòng: `inviteeEmail`, "Người mời" là `inviter.fullName`, ngày gửi `sentAt`, thời gian còn lại tới `expiresAt`, nút "Thu hồi".
   - Bấm "Thu hồi": hỏi xác nhận, rồi gọi `POST /api/groups/{groupId}/invitations/{id}/revoke`. `204`: bỏ dòng đó khỏi bảng. `404` hoặc `409`: hiện `detail` và gọi lại `GET .../invitations`.
   - Sau khi gửi lời mời mới (bước 5), gọi lại `GET .../invitations` để bảng có lời mời vừa gửi.

## 15. Lời mời đang chờ của nhóm: `GET /api/groups/{groupId}/invitations`

Chỉ **Trưởng nhóm** được gọi (#35). Gửi kèm header `Authorization: Bearer <accessToken>`, không có body.

### Thành công: `200 OK`

Trả **mảng** các lời mời **đang chờ và còn hạn** của nhóm (danh sách ngắn, không phân trang), lời mời mới nhất đứng đầu. Có cả lời mời do Trưởng nhóm trước, hoặc do người đã rời nhóm, gửi. Lời mời đã hết hạn được backend chuyển sang `EXPIRED` và không có trong danh sách. Không có lời mời nào thì trả mảng rỗng `[]`.

```json
[
  {
    "id": 12,
    "inviteeEmail": "nam.tran@example.com",
    "role": "MEMBER",
    "inviter": {
      "id": 4,
      "fullName": "Trần Hoàng Nam"
    },
    "sentAt": "2026-12-06T07:32:00Z",
    "expiresAt": "2026-12-13T07:32:00Z"
  }
]
```

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `id` | số | Id lời mời, dùng để thu hồi (mục 16) |
| `inviteeEmail` | chuỗi | Email người được mời |
| `role` | `"MEMBER"` | Vai trò được cấp khi người được mời chấp nhận |
| `inviter` | `{ id: number, fullName: string }` | Người đã gửi lời mời |
| `sentAt` | chuỗi thời điểm UTC | Thời điểm gửi lời mời |
| `expiresAt` | chuỗi thời điểm UTC | Hạn xác nhận |

### Lỗi

Thứ tự kiểm tra: người gọi có thuộc nhóm không (`404`), rồi có phải Trưởng nhóm không (`403`).

| HTTP | `code` | Khi nào | Frontend hiển thị |
|---|---|---|---|
| 400 | `BAD_REQUEST` | `groupId` không phải số | Thông báo lỗi chung |
| 401 | `UNAUTHORIZED` | Thiếu token, token sai hoặc hết hạn | Chuyển về trang Đăng nhập |
| 403 | `FORBIDDEN` | Người gọi thuộc nhóm nhưng không phải Trưởng nhóm | `detail` |
| 404 | `NOT_FOUND` | Nhóm không tồn tại, **hoặc** người gọi không thuộc nhóm (`detail`: "Không tìm thấy nhóm") | Trang "Không tìm thấy nhóm" |

## 16. Thu hồi lời mời: `POST /api/groups/{groupId}/invitations/{invitationId}/revoke`

Chỉ **Trưởng nhóm** được gọi (#35, UC05 kịch bản 2a). Gửi kèm header `Authorization: Bearer <accessToken>`, không có body. Trưởng nhóm thu hồi được mọi lời mời đang chờ của nhóm, kể cả lời mời do người khác gửi.

### Thành công: `204 No Content`

Không có body. Lời mời chuyển sang `REVOKED`: người được mời không còn thấy lời mời ở mục 8, chấp nhận hay từ chối thì nhận `409` `INVITATION_NOT_PENDING`. Trưởng nhóm vẫn mời lại email này được.

Thu hồi và chấp nhận cùng một lời mời gần như cùng lúc thì chỉ một thao tác thành công; không có trường hợp lời mời đã thu hồi mà người được mời vẫn vào nhóm.

### Lỗi

Thứ tự kiểm tra: người gọi có thuộc nhóm không (`404` nhóm), có phải Trưởng nhóm không (`403`), lời mời có thuộc nhóm không (`404` lời mời), rồi trạng thái lời mời (`409`).

| HTTP | `code` | Khi nào | Frontend hiển thị |
|---|---|---|---|
| 400 | `BAD_REQUEST` | `groupId` hoặc `invitationId` không phải số | Thông báo lỗi chung |
| 401 | `UNAUTHORIZED` | Thiếu token, token sai hoặc hết hạn | Chuyển về trang Đăng nhập |
| 403 | `FORBIDDEN` | Người gọi thuộc nhóm nhưng không phải Trưởng nhóm | `detail` |
| 404 | `NOT_FOUND` | Nhóm không tồn tại hoặc người gọi không thuộc nhóm (`detail`: "Không tìm thấy nhóm"); lời mời không tồn tại hoặc thuộc nhóm khác (`detail`: "Không tìm thấy lời mời") | `detail`, rồi tải lại danh sách ở mục 15 |
| 409 | `INVITATION_NOT_PENDING` | Lời mời đã được chấp nhận, từ chối hoặc thu hồi | `detail`, rồi tải lại danh sách ở mục 15 |
| 409 | `INVITATION_EXPIRED` | Lời mời đã hết hạn; backend chuyển lời mời sang `EXPIRED` | `detail`, rồi tải lại danh sách ở mục 15 |
