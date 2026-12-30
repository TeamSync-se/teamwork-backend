# Hợp đồng API: đăng ký, đăng nhập và thông tin cá nhân

> **Hiệu lực:** khi được merge vào `main`. Muốn thay đổi thì mở pull request theo mục 8 của [conventions.md](conventions.md).
> **Issue:** #8 Đăng ký, #9 Đăng nhập, #10 Thông tin cá nhân, #36 Đổi mật khẩu và quên mật khẩu, #69 Ảnh đại diện. **Use Case:** UC01, UC02. **Màn hình prototype:** 1.1 Đăng nhập, 1.2 Đăng ký, 1.3 Thông tin cá nhân, 1.4 Chỉnh sửa thông tin cá nhân. Đổi mật khẩu và quên mật khẩu (FR-03) chưa có màn hình trong prototype.
> Các quy ước chung (định dạng lỗi, cách gửi token, định dạng thời điểm) nằm ở [conventions.md](conventions.md).

| API | Mục đích | Cần đăng nhập |
|---|---|---|
| `POST /api/auth/register` | Tạo tài khoản mới | Không |
| `POST /api/auth/login` | Đăng nhập, nhận token | Không |
| `GET /api/users/me` | Lấy thông tin người đang đăng nhập | Có |
| `PATCH /api/users/me` | Sửa họ tên của người đang đăng nhập | Có |
| `PUT /api/users/me/password` | Đổi mật khẩu của người đang đăng nhập | Có |
| `POST /api/auth/forgot-password` | Yêu cầu gửi email đặt lại mật khẩu | Không |
| `POST /api/auth/reset-password` | Đặt mật khẩu mới bằng token trong email | Không |
| `POST /api/users/me/avatar` | Đặt hoặc thay thế ảnh đại diện | Có |
| `DELETE /api/users/me/avatar` | Xóa ảnh đại diện | Có |

## 1. Đăng ký: `POST /api/auth/register`

### Gửi lên

```json
{
  "fullName": "Nguyễn Văn A",
  "email": "a@example.com",
  "password": "matkhau123",
  "confirmPassword": "matkhau123"
}
```

| Trường | Bắt buộc | Quy tắc |
|---|---|---|
| `fullName` | Có | Không được chỉ có khoảng trắng; tối đa 100 ký tự. Backend bỏ khoảng trắng ở hai đầu |
| `email` | Có | Đúng định dạng email; tối đa 255 ký tự. Không phân biệt chữ hoa, chữ thường; backend lưu ở dạng chữ thường |
| `password` | Có | Từ 8 đến 64 ký tự, và không quá 72 byte khi mã hóa UTF-8 (xem ghi chú dưới bảng) |
| `confirmPassword` | Có | Phải giống `password` |

Giới hạn 72 byte là giới hạn của BCrypt, thuật toán backend dùng để băm mật khẩu. Mật khẩu chỉ gồm chữ không dấu, số và ký hiệu thì 64 ký tự luôn nằm trong giới hạn, vì mỗi ký tự chiếm 1 byte. Một ký tự có dấu như "ệ" chiếm 3 byte, nên mật khẩu dài có nhiều ký tự có dấu có thể vượt giới hạn. Khi đó backend trả lỗi `VALIDATION_ERROR` trên trường `password`, frontend hiện lỗi dưới ô mật khẩu như các lỗi khác.

Frontend nên kiểm tra trước các quy tắc này để báo lỗi ngay trên màn hình, nhưng backend vẫn kiểm tra lại và là bên quyết định cuối cùng.

### Thành công: `201 Created`

```json
{
  "id": 1,
  "fullName": "Nguyễn Văn A",
  "email": "a@example.com",
  "createdAt": "2026-11-13T08:30:00Z",
  "avatarUrl": null
}
```

Đăng ký **không** trả token. Theo UC01 bước 6, sau khi đăng ký thành công, frontend chuyển người dùng sang trang Đăng nhập.

### Lỗi

| HTTP | `code` | Khi nào | Frontend hiển thị |
|---|---|---|---|
| 400 | `VALIDATION_ERROR` | Một hoặc nhiều trường sai quy tắc (UC01 kịch bản 4a) | Lỗi trong `errors` dưới đúng ô nhập |
| 400 | `BAD_REQUEST` | Body không phải JSON hợp lệ, hoặc trường sai kiểu dữ liệu (ví dụ gửi số vào trường chuỗi) | `detail` |
| 409 | `EMAIL_ALREADY_EXISTS` | Email đã được dùng (UC01 kịch bản 4b) | `detail` dưới ô email |

Ví dụ lỗi `400`:

```json
{
  "type": "about:blank",
  "title": "Bad Request",
  "status": 400,
  "detail": "Dữ liệu không hợp lệ",
  "instance": "/api/auth/register",
  "code": "VALIDATION_ERROR",
  "timestamp": "2026-11-13T08:30:00Z",
  "errors": [
    { "field": "fullName", "message": "Họ tên không được để trống" },
    { "field": "confirmPassword", "message": "Mật khẩu xác nhận không khớp" }
  ]
}
```

Ví dụ lỗi `409`:

```json
{
  "type": "about:blank",
  "title": "Conflict",
  "status": 409,
  "detail": "Email đã được sử dụng",
  "instance": "/api/auth/register",
  "code": "EMAIL_ALREADY_EXISTS",
  "timestamp": "2026-11-13T08:30:00Z"
}
```

## 2. Đăng nhập: `POST /api/auth/login`

### Gửi lên

```json
{
  "email": "a@example.com",
  "password": "matkhau123"
}
```

| Trường | Bắt buộc | Quy tắc |
|---|---|---|
| `email` | Có | Đúng định dạng email; không phân biệt chữ hoa, chữ thường |
| `password` | Có | Không được để trống |

### Thành công: `200 OK`

```json
{
  "accessToken": "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.abc123",
  "tokenType": "Bearer",
  "expiresAt": "2026-11-14T08:30:00Z"
}
```

- Token hết hạn sau **1 ngày** (24 giờ), đúng thời điểm ghi trong `expiresAt`. Người dùng làm việc cả buổi không bị đăng xuất; lỡ lộ token thì kẻ gian cũng chỉ dùng được tối đa 1 ngày, vì JWT không thu hồi được trước hạn.
- Không có refresh token. Hết hạn thì người dùng đăng nhập lại.
- Gửi token ở mọi API cần đăng nhập bằng header `Authorization: Bearer <accessToken>`.
- Backend không đặt cookie. Frontend tự giữ token, cách làm gợi ý ở mục 5.

### Lỗi

| HTTP | `code` | Khi nào | Frontend hiển thị |
|---|---|---|---|
| 400 | `VALIDATION_ERROR` | Thiếu email hoặc mật khẩu, email sai định dạng | Lỗi trong `errors` dưới đúng ô nhập |
| 400 | `BAD_REQUEST` | Body không phải JSON hợp lệ, hoặc trường sai kiểu dữ liệu (ví dụ gửi số vào trường chuỗi) | `detail` |
| 401 | `INVALID_CREDENTIALS` | Sai email **hoặc** sai mật khẩu (UC02 kịch bản 4a) | `detail`: "Email hoặc mật khẩu không chính xác" |

Sai email và sai mật khẩu trả **cùng một** thông điệp, để người ngoài không dò được email nào đã có tài khoản.

## 3. Thông tin cá nhân

Bốn API dưới đây luôn làm việc với tài khoản của **người đang đăng nhập**, xác định từ token. Không có API xem hay sửa thông tin của người khác.

### 3.1. Xem: `GET /api/users/me`

Dùng cho màn hình 1.3, và để lấy họ tên sau khi đăng nhập. Gửi kèm header `Authorization: Bearer <accessToken>`, không có body.

#### Thành công: `200 OK`

```json
{
  "id": 1,
  "fullName": "Nguyễn Văn A",
  "email": "a@example.com",
  "createdAt": "2026-11-13T08:30:00Z",
  "avatarUrl": "https://...r2.cloudflarestorage.com/.../avatars/uuid?X-Amz-Expires=3600&X-Amz-Signature=..."
}
```

- `avatarUrl` là URL đã ký tạm thời trên R2 (hết hạn sau **1 giờ**), hoặc `null` khi người dùng chưa có ảnh đại diện (frontend hiển thị chữ cái đầu của họ tên).
- Mỗi lần gọi API sẽ nhận một `avatarUrl` khác nhau, nên **không** lưu URL này lâu dài.
- Nếu thẻ `<img>` tải `avatarUrl` bị lỗi, frontend gọi lại `GET /api/users/me` **một lần** để lấy URL mới; nếu vẫn lỗi thì hiển thị chữ cái đầu của họ tên.

#### Lỗi

| HTTP | `code` | Khi nào |
|---|---|---|
| 401 | `UNAUTHORIZED` | Thiếu token, token sai hoặc hết hạn (UC02 kịch bản 4b) |

### 3.2. Sửa: `PATCH /api/users/me`

Dùng cho màn hình 1.4 (FR-03, UC02 kịch bản 5a). Gửi kèm header `Authorization: Bearer <accessToken>` và `Content-Type: application/json`.

#### Gửi lên

```json
{
  "fullName": "Nguyễn Văn An"
}
```

| Trường | Bắt buộc | Quy tắc |
|---|---|---|
| `fullName` | Có | Giống khi đăng ký: không được chỉ có khoảng trắng; tối đa 100 ký tự. Backend bỏ khoảng trắng ở hai đầu |

- Chỉ **họ tên** được sửa. Email cố định (màn hình 1.4: "Email tài khoản không thể tự thay đổi"). Đổi mật khẩu là API riêng, xem mục 6.1.
- Trường khác gửi kèm, như `email`, `password` hay `id`, bị bỏ qua và không báo lỗi.

#### Thành công: `200 OK`

Trả thông tin tài khoản sau khi sửa, cùng dạng với `GET /api/users/me`:

```json
{
  "id": 1,
  "fullName": "Nguyễn Văn An",
  "email": "a@example.com",
  "createdAt": "2026-11-13T08:30:00Z",
  "avatarUrl": "https://...r2.cloudflarestorage.com/.../avatars/uuid?X-Amz-Expires=3600&X-Amz-Signature=..."
}
```

Token đang dùng vẫn hợp lệ, không cần đăng nhập lại. Frontend dùng luôn response này để cập nhật họ tên đang hiển thị (ví dụ góc trên bên phải), không cần gọi lại `GET /api/users/me`.

#### Lỗi

| HTTP | `code` | Khi nào | Frontend hiển thị |
|---|---|---|---|
| 400 | `VALIDATION_ERROR` | Họ tên trống, chỉ có khoảng trắng hoặc quá 100 ký tự | Lỗi trong `errors` dưới ô họ tên |
| 400 | `BAD_REQUEST` | Body không phải JSON hợp lệ, hoặc trường sai kiểu dữ liệu (ví dụ gửi số vào trường chuỗi) | `detail` |
| 401 | `UNAUTHORIZED` | Thiếu token, token sai hoặc hết hạn (UC02 kịch bản 4b) | Chuyển về trang Đăng nhập |
| 415 | `UNSUPPORTED_MEDIA_TYPE` | Thiếu header `Content-Type: application/json` | `detail` |

Ví dụ lỗi `400`:

```json
{
  "type": "about:blank",
  "title": "Bad Request",
  "status": 400,
  "detail": "Dữ liệu không hợp lệ",
  "instance": "/api/users/me",
  "code": "VALIDATION_ERROR",
  "timestamp": "2026-11-13T08:30:00Z",
  "errors": [
    { "field": "fullName", "message": "Họ tên không được để trống" }
  ]
}
```

### 3.3. Đặt hoặc thay thế ảnh đại diện: `POST /api/users/me/avatar`

Dùng cho màn hình 1.4 (FR-03, #69). Gửi kèm header `Authorization: Bearer <accessToken>` và body dạng `multipart/form-data`. Khi gửi bằng `FormData` trên trình duyệt, **không** tự đặt header `Content-Type` để trình duyệt tự thêm `boundary`.

#### Gửi lên

| Trường | Bắt buộc | Quy tắc |
|---|---|---|
| `file` | Có | Đúng 1 tệp ảnh định dạng JPG hoặc PNG (kiểm tra theo nội dung tệp, không tin phần mở rộng hay `Content-Type` do client gửi), dung lượng tối đa 5 MiB (`5.242.880` byte) |

#### Thành công: `200 OK`

Trả thông tin tài khoản sau khi cập nhật (cùng dạng với `GET /api/users/me`), với `avatarUrl` là URL đã ký cho ảnh mới. Thay đổi ảnh đại diện có hiệu lực ngay lập tức.

#### Lỗi

| HTTP | `code` | Khi nào | Frontend hiển thị |
|---|---|---|---|
| 400 | `VALIDATION_ERROR` | Thiếu `file`, gửi nhiều hơn 1 tệp, tệp rỗng hoặc không phải JPG/PNG | Lỗi trong `errors` trên trường `file` |
| 401 | `UNAUTHORIZED` | Thiếu token, token sai hoặc hết hạn | Chuyển về trang Đăng nhập |
| 413 | `PAYLOAD_TOO_LARGE` | Tệp vượt quá 5 MiB | `detail` |
| 415 | `UNSUPPORTED_MEDIA_TYPE` | Request không phải `multipart/form-data` | `detail` |
| 502 / 503 | `EXTERNAL_SERVICE_ERROR` | Dịch vụ lưu trữ ảnh (R2) lỗi hoặc không phản hồi | `detail` |

### 3.4. Xóa ảnh đại diện: `DELETE /api/users/me/avatar`

Dùng cho màn hình 1.4 (FR-03, #69). Gửi kèm header `Authorization: Bearer <accessToken>`, không có body. Nếu tài khoản chưa có ảnh đại diện, API vẫn thành công. Thay đổi có hiệu lực ngay lập tức.

#### Thành công: `200 OK`

Trả thông tin tài khoản sau khi xóa (cùng dạng với `GET /api/users/me`), với `avatarUrl` là `null`.

#### Lỗi

| HTTP | `code` | Khi nào | Frontend hiển thị |
|---|---|---|---|
| 401 | `UNAUTHORIZED` | Thiếu token, token sai hoặc hết hạn | Chuyển về trang Đăng nhập |

## 4. Luồng sử dụng phía frontend

1. **Đăng ký (màn hình 1.2):** gọi `POST /api/auth/register`.
   - `201`: báo đăng ký thành công, chuyển sang trang Đăng nhập.
   - `400`: hiện lỗi dưới từng ô theo `errors[].field`.
   - `409`: hiện `detail` dưới ô email.
2. **Đăng nhập (màn hình 1.1):** gọi `POST /api/auth/login`.
   - `200`: lưu token theo mục 5, gọi `GET /api/users/me` để lấy họ tên, rồi vào Dashboard.
   - `401` với mã `INVALID_CREDENTIALS`: hiện `detail` trên form, giữ nguyên email đã nhập.
3. **Thông tin cá nhân (màn hình 1.3, 1.4):** gọi `GET /api/users/me` để hiển thị; khi nhấn "Lưu thay đổi" thì gọi `PATCH /api/users/me`. Việc đổi hoặc xóa ảnh đại diện qua `POST` / `DELETE /api/users/me/avatar` có hiệu lực ngay lập tức; nút "Hủy" trên màn hình 1.4 chỉ bỏ phần thay đổi họ tên chưa lưu, không hoàn tác ảnh đại diện.
   - `200`: cập nhật họ tên đang hiển thị theo response, quay lại màn hình Thông tin cá nhân.
   - `400` với mã `VALIDATION_ERROR`: hiện lỗi dưới ô họ tên theo `errors[].field`.
4. **Đổi mật khẩu (ở trang hồ sơ), quên mật khẩu và đặt lại mật khẩu:** xem mục 6.4.
5. **Các API khác:** luôn gửi header `Authorization`. Nhận `401` thì xóa token và chuyển về trang Đăng nhập.
6. **Đăng xuất:** frontend xóa token. Backend không có API đăng xuất, vì token không lưu trạng thái ở phía backend.

`401` ở API đăng nhập nghĩa là **sai thông tin đăng nhập**, nên hiện thông báo trên form. `401` ở mọi API khác nghĩa là **phiên đã hết**, nên chuyển về trang Đăng nhập. Frontend phân biệt hai trường hợp bằng `code`.

## 5. Giữ phiên phía frontend (gợi ý)

Phần này là gợi ý cho frontend, không ràng buộc backend. Backend chỉ cần nhận đúng header `Authorization: Bearer <accessToken>`.

1. **Lưu token vào cookie của frontend** ngay sau khi đăng nhập thành công: `Path=/`, `SameSite=Lax`, hết hạn đúng `expiresAt`, thêm `Secure` khi chạy HTTPS. Không đặt `HttpOnly`, vì JavaScript cần đọc token để gắn vào header và để kết nối WebSocket.
2. **Chặn trang chưa đăng nhập** bằng middleware (proxy) của Next.js: không có cookie, hoặc cookie đã hết hạn, thì chuyển về `/login`. Đoạn này chạy trước khi trả trang nên không bị nháy trang.
3. **Gắn token khi gọi API:** `lib/api-client.ts` đọc cookie và thêm header `Authorization`. Server Component cũng đọc được cookie này để gọi backend.
4. **Nhận `401` với mã `UNAUTHORIZED`** ở bất kỳ API nào: xóa cookie, chuyển về `/login`.
5. **Đăng xuất:** xóa cookie. Backend không có API đăng xuất.
6. **WebSocket (nhắn tin realtime, issue #17):** gửi token trong header `Authorization` của khung `CONNECT` khi kết nối STOMP. Chi tiết xem [realtime.md](realtime.md).

Middleware chỉ kiểm tra cookie có tồn tại và còn hạn, không kiểm tra được token thật hay giả, vì khóa ký chỉ backend có. Việc chặn trang ở frontend là để trải nghiệm tốt hơn; việc bảo vệ dữ liệu là của backend, vì mọi API đều kiểm tra token.

**Vì sao không dùng cookie `httpOnly` do backend đặt:** cách đó an toàn hơn trước tấn công XSS, nhưng buộc frontend và backend khi triển khai phải chung một tên miền gốc, nếu không trình duyệt dễ chặn cookie. Backend cũng phải thêm API đăng xuất và cấu hình CORS cho phép gửi cookie. Nhóm chọn token để không bị ràng buộc cách triển khai. Bù lại, frontend giữ an toàn trước XSS bằng cách không chèn HTML lấy từ dữ liệu người dùng vào trang (không dùng `dangerouslySetInnerHTML` với dữ liệu đó).

## 6. Đổi mật khẩu và quên mật khẩu

Quy tắc chung của mật khẩu mới ở mục 6.1 và 6.3:

| Trường | Bắt buộc | Quy tắc |
|---|---|---|
| `newPassword` | Có | Giống `password` khi đăng ký (mục 1): từ 8 đến 64 ký tự, không quá 72 byte UTF-8. Phải khác mật khẩu hiện tại |
| `confirmPassword` | Có | Phải giống `newPassword` |

**Token đăng nhập đã phát hành vẫn còn hiệu lực** tới hết hạn (tối đa 1 ngày) sau khi đổi hoặc đặt lại mật khẩu, trên mọi thiết bị, vì JWT không thu hồi được (mục 2).

### 6.1. Đổi mật khẩu: `PUT /api/users/me/password`

Gửi kèm header `Authorization: Bearer <accessToken>` và `Content-Type: application/json`.

#### Gửi lên

```json
{
  "currentPassword": "matkhau123",
  "newPassword": "matkhaumoi456",
  "confirmPassword": "matkhaumoi456"
}
```

`currentPassword` bắt buộc và phải đúng mật khẩu đang dùng. Hai trường còn lại theo bảng ở đầu mục 6.

#### Thành công: `204 No Content`

Không có body. Người dùng vẫn đăng nhập, frontend giữ nguyên token đang có. Từ lần đăng nhập sau phải dùng mật khẩu mới.

#### Lỗi

| HTTP | `code` | Khi nào | Frontend hiển thị |
|---|---|---|---|
| 400 | `VALIDATION_ERROR` trên `currentPassword` | Để trống, hoặc không đúng mật khẩu hiện tại | Lỗi dưới ô mật khẩu hiện tại |
| 400 | `VALIDATION_ERROR` trên `newPassword` | Sai quy tắc, hoặc trùng mật khẩu hiện tại | Lỗi dưới ô mật khẩu mới |
| 400 | `VALIDATION_ERROR` trên `confirmPassword` | Để trống, hoặc khác `newPassword` | Lỗi dưới ô xác nhận |
| 400 | `BAD_REQUEST` | Body không phải JSON hợp lệ, hoặc trường sai kiểu dữ liệu (ví dụ gửi số vào trường chuỗi) | `detail` |
| 401 | `UNAUTHORIZED` | Thiếu token, token sai hoặc hết hạn | Chuyển về trang Đăng nhập |
| 415 | `UNSUPPORTED_MEDIA_TYPE` | Thiếu header `Content-Type: application/json` | `detail` |

Sai mật khẩu hiện tại trả `400`, **không** trả `401`, để frontend không nhầm là phiên đã hết và đăng xuất người dùng.

Backend kiểm tra ô trống, độ dài và xác nhận trước; các ô này hợp lệ rồi mới so với mật khẩu hiện tại. Vì vậy có thể sửa xong lỗi đầu mới thấy lỗi "không đúng mật khẩu hiện tại".

Ví dụ lỗi sai mật khẩu hiện tại:

```json
{
  "type": "about:blank",
  "title": "Bad Request",
  "status": 400,
  "detail": "Dữ liệu không hợp lệ",
  "instance": "/api/users/me/password",
  "code": "VALIDATION_ERROR",
  "timestamp": "2026-12-26T08:30:00Z",
  "errors": [
    { "field": "currentPassword", "message": "Mật khẩu hiện tại không đúng" }
  ]
}
```

### 6.2. Quên mật khẩu: `POST /api/auth/forgot-password`

#### Gửi lên

```json
{
  "email": "a@example.com"
}
```

| Trường | Bắt buộc | Quy tắc |
|---|---|---|
| `email` | Có | Đúng định dạng email. Backend bỏ khoảng trắng ở hai đầu, không phân biệt chữ hoa, chữ thường |

#### Thành công: `204 No Content`

Không có body. **Luôn trả `204` khi email đúng định dạng**, kể cả khi email không có tài khoản, để người ngoài không dò được email nào đã đăng ký. `204` cũng không có nghĩa là email chắc chắn đã được gửi:

- Email có tài khoản thì nhận một thư chứa liên kết `{FRONTEND_URL}/reset-password?token=<token>`. Liên kết hết hạn sau **30 phút** và chỉ dùng được một lần.
- Mỗi email nhận tối đa **1 thư mỗi 60 giây**. Yêu cầu thêm trong khoảng đó vẫn trả `204` nhưng không gửi thư.
- Thư được gửi sau khi trả response; gửi thất bại thì chỉ ghi vào log của backend.
- Môi trường chưa cấu hình `MAIL_HOST` (gồm server test hiện nay) thì không gửi thư.

#### Lỗi

| HTTP | `code` | Khi nào | Frontend hiển thị |
|---|---|---|---|
| 400 | `VALIDATION_ERROR` | Email trống hoặc sai định dạng | Lỗi trong `errors` dưới ô email |
| 400 | `BAD_REQUEST` | Body không phải JSON hợp lệ, hoặc trường sai kiểu dữ liệu (ví dụ gửi số vào trường chuỗi) | `detail` |
| 415 | `UNSUPPORTED_MEDIA_TYPE` | Thiếu header `Content-Type: application/json` | `detail` |

### 6.3. Đặt lại mật khẩu: `POST /api/auth/reset-password`

#### Gửi lên

```json
{
  "token": "<token lấy từ liên kết trong email>",
  "newPassword": "matkhaumoi456",
  "confirmPassword": "matkhaumoi456"
}
```

`token` là giá trị của tham số `token` trên địa chỉ trang, gửi nguyên văn. Hai trường còn lại theo bảng ở đầu mục 6.

#### Thành công: `204 No Content`

Không có body và **không** trả token đăng nhập. Frontend chuyển về trang Đăng nhập.

#### Lỗi

| HTTP | `code` | Khi nào | Frontend hiển thị |
|---|---|---|---|
| 400 | `VALIDATION_ERROR` | `newPassword` hoặc `confirmPassword` sai quy tắc, hoặc `newPassword` trùng mật khẩu hiện tại | Lỗi trong `errors` dưới đúng ô nhập; người dùng sửa rồi gửi lại với cùng token |
| 400 | `INVALID_RESET_TOKEN` | Token thiếu, sai, hết hạn, đã dùng, hoặc tài khoản không còn | `detail`, kèm liên kết tới trang Quên mật khẩu |
| 400 | `BAD_REQUEST` | Body không phải JSON hợp lệ, hoặc trường sai kiểu dữ liệu (ví dụ gửi số vào trường chuỗi) | `detail` |
| 415 | `UNSUPPORTED_MEDIA_TYPE` | Thiếu header `Content-Type: application/json` | `detail` |

- Mọi trường hợp token không dùng được đều trả cùng một thông điệp, không cho biết lý do cụ thể.
- Đổi mật khẩu bằng bất kỳ cách nào cũng làm mọi liên kết đặt lại đã gửi trước đó mất hiệu lực.
- Token đặt lại không dùng thay token đăng nhập được, và ngược lại: gửi token đặt lại vào API cần đăng nhập nhận `401 UNAUTHORIZED`; gửi token đăng nhập vào API này nhận `400 INVALID_RESET_TOKEN`.

Ví dụ lỗi token:

```json
{
  "type": "about:blank",
  "title": "Bad Request",
  "status": 400,
  "detail": "Liên kết đặt lại mật khẩu không hợp lệ hoặc đã hết hạn",
  "instance": "/api/auth/reset-password",
  "code": "INVALID_RESET_TOKEN",
  "timestamp": "2026-12-26T08:30:00Z"
}
```

### 6.4. Luồng phía frontend

1. **Đổi mật khẩu ở trang hồ sơ:** ba ô mật khẩu hiện tại, mật khẩu mới, xác nhận. Nhận `204` thì báo thành công và xóa trắng các ô; không đăng xuất.
2. **Trang Quên mật khẩu** (mở từ trang Đăng nhập): một ô email. Nhận `204` thì luôn hiện cùng một câu, ví dụ "Nếu email này có tài khoản, bạn sẽ nhận được liên kết đặt lại mật khẩu trong ít phút". Không viết "đã gửi email". Nên khóa nút gửi lại trong 60 giây.
3. **Trang `/reset-password`:** đường dẫn này cố định vì nằm trong email, và phải mở được khi chưa đăng nhập.
   - Đọc `token` từ địa chỉ trang, hiện ô mật khẩu mới và xác nhận. Không có API kiểm tra trước token; token hỏng chỉ biết khi gửi.
   - `204`: báo thành công, xóa token đăng nhập cũ nếu trình duyệt còn giữ, chuyển về trang Đăng nhập.
   - `400` với mã `INVALID_RESET_TOKEN`: hiện `detail` và liên kết tới trang Quên mật khẩu.
   - Không ghi token vào log hay công cụ thống kê, không nhúng tài nguyên của bên thứ ba vào trang này, vì địa chỉ trang chứa token.
