# API thảo luận theo thread

> Tuân theo [quy ước API chung](conventions.md), UC08 và PA03 mục 4.2.7.

## 1. Định danh và quyền truy cập

- Mỗi tài nguyên (`RESOURCE`) hoặc nhiệm vụ (`TASK`) có sẵn một thread, kể cả khi chưa có phản hồi. Không có bảng `threads`, API tạo thread hay trường `threadId`.
- Một thread được xác định bởi `groupId`, `targetType` và `targetId`. `RESOURCE` id 5 và `TASK` id 5 là hai thread khác nhau.
- Cả `LEADER` và `MEMBER` hiện tại đều xem và gửi phản hồi được, kể cả lịch sử trước ngày tham gia nhóm. Người gọi lấy từ JWT qua header `Authorization: Bearer <accessToken>`.
- Backend gọi `GroupAccessService.requireMember` trước khi đọc/ghi dữ liệu nhóm, rồi tìm đối tượng theo cả `targetId` và `groupId`. Nhóm không tồn tại, người ngoài nhóm (gồm người vừa bị loại), đối tượng không tồn tại hoặc thuộc nhóm khác đều trả `404 NOT_FOUND`.
- Phản hồi cũ của người bị loại khỏi nhóm vẫn còn và vẫn trả đúng `sender`.

## 2. Cấu trúc một phản hồi

Response của `POST`, từng phần tử `items` của `GET` và nội dung khung STOMP `MESSAGE` dùng cùng cấu trúc, không bọc thêm:

```json
{
  "id": 42,
  "groupId": 5,
  "targetType": "RESOURCE",
  "targetId": 12,
  "content": "Mình đã xem bản thiết kế.\nCần bổ sung trạng thái lỗi.",
  "sender": {
    "id": 7,
    "fullName": "Nguyễn Minh Tuấn"
  },
  "createdAt": "2026-12-16T08:30:00Z"
}
```

| Trường | Kiểu | Ý nghĩa |
| --- | --- | --- |
| `id` | số nguyên | Mã phản hồi, dùng bỏ trùng giữa REST và STOMP. |
| `groupId` | số nguyên | Nhóm chứa đối tượng gốc. |
| `targetType` | `RESOURCE` hoặc `TASK` | Loại đối tượng gốc, phân biệt cả khi hai đối tượng trùng id. |
| `targetId` | số nguyên dương | Mã tài nguyên hoặc nhiệm vụ thuộc nhóm. |
| `content` | chuỗi | Văn bản thuần đã bỏ khoảng trắng hai đầu, giữ xuống dòng ở giữa. |
| `sender` | đối tượng `{ id, fullName }` | Người gửi lấy từ JWT lúc gửi; không nhận `senderId` từ client. |
| `createdAt` | chuỗi ISO 8601 UTC, kết thúc `Z` | Thời điểm tạo phản hồi tại máy chủ. |

Frontend render `content` dưới dạng text và thoát HTML; không diễn giải HTML hay Markdown. Thông tin tài nguyên/nhiệm vụ lấy từ API của phân hệ tương ứng, không nằm trong response phản hồi.

## 3. Gửi phản hồi

`POST /api/groups/{groupId}/thread-messages`

Header bắt buộc: `Content-Type: application/json` và `Authorization: Bearer <accessToken>`.

```json
{
  "targetType": "RESOURCE",
  "targetId": 12,
  "content": "Mình đã xem bản thiết kế."
}
```

- Ba trường đều bắt buộc, không nhận `null`. `targetType` chỉ nhận đúng `RESOURCE` hoặc `TASK`, phân biệt hoa/thường; `targetId > 0`.
- Backend gọi `String.strip()` trước khi kiểm tra và lưu `content`. Sau khi strip, nội dung phải có từ 1 đến 2000 đơn vị UTF-16, tính bằng `String.length()` (tương ứng `string.length` trong JavaScript; emoji có thể chiếm 2 đơn vị).
- Thiếu, rỗng hoặc chỉ có khoảng trắng: lỗi trường `content` là `Phản hồi không được để trống`. Quá giới hạn: `Phản hồi không được dài quá 2000 ký tự`.
- Thành công trả `201 Created` với cấu trúc ở mục 2; phản hồi đã lưu vào CSDL.
- Gửi lỗi không tạo dòng dữ liệu và không phát sự kiện realtime. Hai lần `POST` hợp lệ riêng biệt có thể tạo hai phản hồi; frontend khóa nút gửi trong lúc chờ để tránh gửi trùng ngoài ý muốn.

## 4. Đọc lịch sử phản hồi

`GET /api/groups/{groupId}/thread-messages?targetType=RESOURCE&targetId=12&page=0&size=20`

| Tham số | Quy tắc |
| --- | --- |
| `targetType` | Bắt buộc, `RESOURCE` hoặc `TASK`. |
| `targetId` | Bắt buộc, số nguyên dương. |
| `page` | Tùy chọn, mặc định `0`, không âm. |
| `size` | Tùy chọn, mặc định `20`, từ `1` đến `100`. |

Response `200 OK`:

```json
{
  "items": [
    {
      "id": 42,
      "groupId": 5,
      "targetType": "RESOURCE",
      "targetId": 12,
      "content": "Mình đã xem bản thiết kế.",
      "sender": { "id": 7, "fullName": "Nguyễn Minh Tuấn" },
      "createdAt": "2026-12-16T08:30:00Z"
    }
  ],
  "page": 0,
  "size": 20,
  "totalItems": 1,
  "totalPages": 1
}
```

- Trang `0` chứa phản hồi mới nhất; trong từng trang, `items` xếp `createdAt DESC, id DESC`. `id` phân định thứ tự khi thời điểm trùng nhau.
- `totalItems` là tổng phản hồi của đúng thread, dùng cho nhãn `N phản hồi` / `N trao đổi`; không phải tổng phản hồi của nhóm hoặc số phần tử của trang hiện tại.
- Đối tượng hợp lệ chưa có phản hồi trả `items: []`, `totalItems: 0`, `totalPages: 0`. Trang vượt tổng số trang trả `items: []` và giữ tổng thực tế.
- Frontend đảo `items` thành cũ đến mới, cuộn xuống cuối khi mở; cuộn lên để lấy trang tiếp theo và chèn lên đầu. Bỏ trùng theo `id` khi ghép trang, response gửi và sự kiện realtime.

## 5. Lỗi REST

Mọi lỗi theo `application/problem+json` của [quy ước chung](conventions.md#5-định-dạng-lỗi). Chỉ `VALIDATION_ERROR` có `errors` dạng mảng `{ field, message }`; frontend xử lý bằng `code`, hiển thị `detail` và lỗi dưới ô nhập tương ứng.

| HTTP | `code` | Trường hợp |
| --- | --- | --- |
| 401 | `UNAUTHORIZED` | Thiếu token, token sai hoặc hết hạn. |
| 400 | `VALIDATION_ERROR` | `POST` thiếu/null `targetType`, `targetId`, `content`; nội dung rỗng, chỉ khoảng trắng hoặc quá 2000 đơn vị sau strip; `targetId <= 0` ở `POST` hoặc `GET`; `page < 0`; `size` ngoài 1..100. Trường lỗi tương ứng: `targetType`, `targetId`, `content`, `page`, `size`. |
| 400 | `BAD_REQUEST` | JSON hỏng, `targetType` ngoài tập cho phép hoặc sai hoa/thường, tham số sai kiểu, thiếu query bắt buộc `targetType` hoặc `targetId`. |
| 415 | `UNSUPPORTED_MEDIA_TYPE` | Gửi body `POST` mà thiếu `Content-Type: application/json` hoặc dùng kiểu dữ liệu khác. |
| 404 | `NOT_FOUND` | Nhóm không tồn tại hoặc người gọi không còn thuộc nhóm; đối tượng không tồn tại, đã xóa hoặc thuộc nhóm khác. |
| 500 | `INTERNAL_ERROR` | Lỗi máy chủ không lường trước; không lộ chi tiết nội bộ. |

Thứ tự xử lý: xác thực (`401`) → cú pháp/ràng buộc đầu vào (`400`, `415`) → quyền thành viên và đối tượng trong nhóm (`404`). Hai vai trò có cùng quyền nên các thao tác này không cần lỗi `403` riêng.

## 6. Realtime

- Kênh bổ sung vào hợp đồng [realtime.md](realtime.md): `/topic/groups/{groupId}/thread-messages`. Kết nối `/ws`, xác thực `CONNECT`, heartbeat và lỗi STOMP theo hợp đồng đó.
- Chỉ nhận qua STOMP; gửi phản hồi bằng REST, backend từ chối mọi khung `SEND`.
- Đích đăng ký phải khớp toàn bộ đường dẫn với `groupId` số nguyên dương, không nhận ký tự đại diện. Backend kiểm tra tư cách thành viên tại `SUBSCRIBE` và kiểm tra lại từng người nhận trước mỗi lần đẩy.
- Một kênh nhóm dùng chung cho tất cả thread của nhóm. Frontend chỉ nhận vào thread đang mở khi **cả** `targetType` và `targetId` khớp, đồng thời bảo đảm `groupId` khớp nhóm đang xem.
- Chỉ phát sau khi giao dịch ghi phản hồi đã commit. Mỗi phản hồi tạo thành công phát một sự kiện với payload mục 2. Người gửi đang đăng ký cũng nhận sự kiện của chính mình; frontend bỏ trùng theo `id`.
- Broker phát lỗi: ghi log, `POST` vẫn trả `201`. REST là nguồn đọc lại; không có cam kết giao đúng một lần tới client qua các lần mất kết nối.
- Sau khi kết nối lại, tải lại trang `0` của đúng thread và ghép bỏ trùng. Có thể tải thêm lịch sử nếu khoảng mất kết nối vượt một trang.
- Thành viên bị loại ngừng nhận dữ liệu dù phiên đăng ký cũ còn sống.

## 7. Điểm nối nội bộ cho AI (#25)

`ThreadMessageService.findRecent(groupId, userId, targetType, targetId, from, to, limit)` không phải API HTTP mới.

- `targetType` dùng enum `ThreadTargetType` (`RESOURCE`, `TASK`); `from`, `to` dùng `Instant`, có thể `null`.
- Tự kiểm tra quyền thành viên và đối tượng gốc thuộc nhóm, sai trả `404 NOT_FOUND`.
- Lọc đúng nhóm, loại và mã đối tượng, với `createdAt` thuộc `[from, to]` tính cả hai đầu. Đầu `null` không giới hạn đầu đó.
- Chọn tối đa `limit` phản hồi gần nhất, rồi trả danh sách cấu trúc mục 2 theo `createdAt ASC, id ASC`.
- Bên gọi #25 kiểm tra `limit` trong 1..100 trước khi gọi và chỉ đọc qua service này, không tự truy vấn `thread_messages`.

## 8. Giới hạn phạm vi

- Theo AC #24, không nối thread vào một tin nhắn nhóm gốc, không làm lượt thích, nhắc tên, thông báo người theo dõi, tệp đính kèm hay AI tóm tắt.
- Không cung cấp API sửa/xóa phản hồi hoặc tạo/xóa đối tượng gốc trong issue này. Khi có chức năng xóa tài nguyên/nhiệm vụ, chức năng đó phải xóa phản hồi tương ứng trong cùng giao dịch vì `target_id` không có khóa ngoại.
- Mô hình dữ liệu theo PA03 mục 4.2.7; các phần prototype ngoài phạm vi trên tuân theo phần giới hạn đã ghi trong AC #24.
