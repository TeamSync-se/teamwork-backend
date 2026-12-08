# API tài nguyên nhóm

## Tải một tệp lên nhóm

Màn 4.2 gọi `POST /api/groups/{groupId}/resources` với JWT của thành viên nhóm. Trình duyệt tạo `FormData` và tự đặt header `Content-Type` kèm multipart boundary. Khi người dùng chọn nhiều tệp, frontend gửi một request cho mỗi tệp.

| Phần multipart | Quy tắc |
| --- | --- |
| `file` | Bắt buộc, đúng một tệp, từ 1 đến 52.428.800 byte (50 MiB). Backend lấy tên sau dấu phân cách đường dẫn cuối cùng, bỏ khoảng trắng hai đầu và chấp nhận từ 1 đến 255 ký tự. |
| `description` | Tùy chọn, tối đa 500 ký tự sau khi bỏ khoảng trắng hai đầu. Bỏ qua hoặc gửi chuỗi trắng đều cho giá trị `null`. |

Backend xác định `contentType` theo đuôi tên tệp, chấp nhận cả chữ hoa và chữ thường.

| Đuôi tệp | `contentType` |
| --- | --- |
| `.pdf` | `application/pdf` |
| `.docx` | `application/vnd.openxmlformats-officedocument.wordprocessingml.document` |
| `.png` | `image/png` |
| `.jpg`, `.jpeg` | `image/jpeg` |
| `.fig` | `application/octet-stream` |
| `.zip` | `application/zip` |

Khi nhận `201 Created`, frontend dùng tài nguyên trả về để cập nhật danh sách và báo tải lên thành công. Hai lần tải cùng tên tạo hai `id` riêng.

```json
{
  "id": 18,
  "fileName": "BaoCaoKhaoSat_v1.pdf",
  "description": null,
  "contentType": "application/pdf",
  "sizeBytes": 4823450,
  "uploader": { "id": 7, "fullName": "Nguyễn Minh Tuấn" },
  "createdAt": "2026-12-07T15:40:00Z"
}
```

## Xử lý lỗi ở màn 4.2

Backend trả `application/problem+json` theo [quy ước chung](conventions.md). Frontend hiển thị lỗi của từng trường trong `errors` khi có, hoặc hiển thị `detail` cho lần tải thất bại.

| HTTP | `code` | Trường hợp |
| --- | --- | --- |
| 400 | `VALIDATION_ERROR` | Lỗi trường `file` hoặc `description` theo quy tắc trên. |
| 400 | `BAD_REQUEST` | `groupId` sai định dạng. |
| 401 | `UNAUTHORIZED` | Thiếu JWT, JWT sai hoặc hết hạn. |
| 404 | `NOT_FOUND` | Nhóm không tồn tại hoặc người gọi không thuộc nhóm. |
| 413 | `PAYLOAD_TOO_LARGE` | Tệp vượt 50 MiB. |
| 415 | `UNSUPPORTED_MEDIA_TYPE` | Body sai kiểu. Endpoint nhận `multipart/form-data`. |
| 502, 503 | `EXTERNAL_SERVICE_ERROR` | R2 báo lỗi hoặc không phản hồi. Người dùng có thể thử lại. |
| 500 | `INTERNAL_ERROR` | Backend gặp lỗi khi xử lý hoặc lưu thông tin tài nguyên. |
