# API tài nguyên nhóm

| API | Mục đích | Màn hình |
| --- | --- | --- |
| `POST /api/groups/{groupId}/resources` | Tải một tệp lên nhóm | 4.2 |
| `GET /api/groups/{groupId}/resources` | Danh sách tài nguyên của nhóm, có phân trang và tìm theo tên tệp | 4.1 |
| `GET /api/groups/{groupId}/resources/{resourceId}` | Thông tin một tài nguyên | 4.3 |
| `GET /api/groups/{groupId}/resources/{resourceId}/download-url` | Xin URL tải tệp xuống, có hạn 5 phút | 4.1, 4.3 |
| `GET /api/groups/{groupId}/resources/{resourceId}/preview-url` | Xin URL xem trước ảnh hoặc PDF, có hạn 5 phút | 4.3 |

Mọi API cần JWT của thành viên nhóm. Trưởng nhóm và thành viên thường có quyền như nhau: tải lên, xem và tải xuống mọi tài nguyên của nhóm, kể cả tài nguyên do người khác tải lên (QĐ04). Không API nào trả khóa lưu trữ hay đường dẫn cố định tới tệp.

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

## Danh sách tài nguyên

Màn 4.1 gọi `GET /api/groups/{groupId}/resources`.

| Tham số query | Quy tắc |
| --- | --- |
| `page` | Tùy chọn, số trang đếm từ 0, mặc định 0. |
| `size` | Tùy chọn, số tài nguyên mỗi trang, từ 1 đến 100, mặc định 20. |
| `q` | Tùy chọn. Chỉ lấy tài nguyên có tên tệp chứa chuỗi này, không phân biệt hoa thường. Backend bỏ khoảng trắng hai đầu; bỏ qua hoặc gửi chuỗi trắng thì không lọc. `%` và `_` được hiểu là ký tự thường. |

Response `200 OK` theo dạng phân trang ở mục 7 của [quy ước chung](conventions.md). Mỗi phần tử của `items` có cùng dạng với tài nguyên trả về khi tải lên. Tài nguyên mới tải lên đứng trước: `createdAt` giảm dần, cùng thời điểm thì `id` lớn hơn đứng trước, nên thứ tự không đổi khi chuyển trang.

```json
{
  "items": [
    {
      "id": 18,
      "fileName": "DacTaYeuCau.pdf",
      "description": "Tài liệu đặc tả yêu cầu phần mềm",
      "contentType": "application/pdf",
      "sizeBytes": 3355443,
      "uploader": { "id": 7, "fullName": "Trần Hoàng Nam" },
      "createdAt": "2026-12-07T07:20:00Z"
    }
  ],
  "page": 0,
  "size": 20,
  "totalItems": 4,
  "totalPages": 1
}
```

Frontend dùng `totalItems` cho dòng "N tài nguyên", lấy cột "Loại tệp" từ `contentType` hoặc đuôi của `fileName`, và cột "Kích thước" từ `sizeBytes`. Nhóm chưa có tài nguyên, hoặc không có tệp nào khớp `q`, trả `items` rỗng và `totalItems` bằng 0. Khi người dùng gõ vào ô tìm kiếm, frontend nên chờ người dùng ngừng gõ rồi mới gọi, và đưa `page` về 0.

## Chi tiết tài nguyên

Màn 4.3 gọi `GET /api/groups/{groupId}/resources/{resourceId}` và nhận `200 OK` với một tài nguyên cùng dạng với khi tải lên. Ô "Mã ID" và "Mã nhận diện" trên prototype hiển thị `id`; PA03 không có mã dạng "RES-CNPM-001".

## URL tải xuống

Nút "Tải xuống" ở màn 4.1 và 4.3 gọi `GET /api/groups/{groupId}/resources/{resourceId}/download-url`. Backend kiểm tra quyền rồi ký một URL chỉ đọc được đúng tệp đó trên Cloudflare R2, có hạn 5 phút. Tệp không đi qua backend.

```json
{
  "url": "https://<account>.r2.cloudflarestorage.com/<bucket>/<khóa tệp>?response-content-disposition=...&X-Amz-Expires=300&X-Amz-Signature=...",
  "expiresAt": "2026-12-08T10:05:00Z"
}
```

- Frontend mở `url` bằng điều hướng (`window.location.assign(url)` hoặc thẻ `<a href>`), không dùng `fetch`. R2 trả header `Content-Disposition: attachment` nên trình duyệt tự tải tệp về với đúng tên `fileName`, kể cả tên có dấu tiếng Việt hoặc khoảng trắng. Bucket không cần mở CORS.
- Backend không chuyển hướng `302`. Nếu chuyển hướng, `fetch` sẽ tự đi theo và đọc cả tệp vào bộ nhớ.
- Mỗi lần bấm "Tải xuống", frontend gọi lại API này. Không lưu `url` để dùng sau: quá `expiresAt` thì R2 từ chối URL.
- URL đã cấp vẫn dùng được đến khi hết hạn, kể cả khi người nhận vừa bị loại khỏi nhóm. Lần xin URL kế tiếp của người đó nhận `404`.
- `url` không phải đường dẫn cố định của tệp: không lưu vào dữ liệu khác hay gửi cho người khác.

## URL xem trước

Nút "Xem trước nhanh" ở màn 4.3 gọi `GET /api/groups/{groupId}/resources/{resourceId}/preview-url`. Backend kiểm tra quyền, sự tồn tại và định dạng rồi ký một URL chỉ đọc được đúng tệp đó trên Cloudflare R2, có hạn 5 phút. API chỉ hỗ trợ ảnh PNG, JPG (`image/png`, `image/jpeg`) và tệp PDF (`application/pdf`) theo `contentType` đã lưu. Response có cấu trúc giống `download-url`, nhưng URL trả header `Content-Disposition: inline` kèm `Content-Type` để trình duyệt hiển thị trực tiếp thay vì tải về.

- Frontend ẩn hoặc hiện nút "Xem trước nhanh" dựa theo `contentType` của tài nguyên (`image/png`, `image/jpeg`, `application/pdf`).
- Chỉ gọi API khi người dùng mở khung xem trước. Không lưu `url` để dùng sau: quá `expiresAt` thì R2 từ chối URL và cần gọi lại API.
- Với ảnh, hiển thị bằng thẻ `<img>` và xử lý tệp hỏng bằng `onError`.
- Với PDF, hiển thị bằng thẻ `<iframe>`. Vì `<iframe>` không phát hiện được lỗi tải tệp, luôn đặt kèm nút "Tải xuống" bên cạnh.
- Backend ký URL mà không hỏi R2 trước, nên tệp bị thiếu hoặc hỏng chỉ lộ ra khi trình duyệt tải `url`.
- Trên thiết bị di động, với PDF hãy dùng nút "Tải xuống" thay cho khung xem trước (Chrome trên Android không có trình xem PDF nhúng); ảnh vẫn dùng `<img>`.
- Bucket không cần mở CORS cho cách này (nếu dùng PDF.js thì mới cần mở CORS).
- URL đã cấp vẫn dùng được đến khi hết hạn, kể cả khi người nhận vừa bị loại khỏi nhóm.

## Xử lý lỗi ở màn 4.1 và 4.3

Bốn API trên trả lỗi `application/problem+json` theo [quy ước chung](conventions.md).

| HTTP | `code` | Trường hợp |
| --- | --- | --- |
| 400 | `VALIDATION_ERROR` | `page` âm, `size` ngoài khoảng 1 đến 100, hoặc `q` chứa ký tự NUL (`%00`). `field` trong `errors` là `page`, `size` hoặc `q`. |
| 400 | `BAD_REQUEST` | `groupId`, `resourceId`, `page` hoặc `size` không phải số. |
| 401 | `UNAUTHORIZED` | Thiếu JWT, JWT sai hoặc hết hạn. |
| 404 | `NOT_FOUND` | Nhóm không tồn tại hoặc người gọi không thuộc nhóm, kể cả vừa bị loại (`detail`: "Không tìm thấy nhóm"). Frontend hiển thị trang "Không tìm thấy nhóm". |
| 404 | `NOT_FOUND` | `resourceId` không tồn tại hoặc thuộc nhóm khác (`detail`: "Không tìm thấy tài nguyên"). Frontend hiển thị `detail` rồi quay về danh sách tài nguyên. |
| 400 | `PREVIEW_NOT_SUPPORTED` | `preview-url` được gọi cho tệp không phải PNG, JPG hoặc PDF (`detail`: "Chỉ xem trước được ảnh PNG, JPG và tệp PDF"). Chỉ kiểm tra sau quyền thành viên và sự tồn tại của tài nguyên. |
| 500 | `INTERNAL_ERROR` | Backend gặp lỗi khi đọc tài nguyên hoặc ký URL. |
