# API AI tóm tắt trao đổi

| API | Mục đích | Màn hình |
| --- | --- | --- |
| `POST /api/groups/{groupId}/ai/summaries` | Yêu cầu AI tóm tắt một đoạn trao đổi của nhóm | 3.3 |

API cần JWT của thành viên nhóm. Trưởng nhóm và thành viên thường có quyền như nhau. Người ngoài nhóm (kể cả thành viên vừa bị loại) nhận `404 Not Found`. Với nguồn `THREAD`, đối tượng gắn thread phải thuộc nhóm, nếu không cũng nhận `404 Not Found`.

Backend chỉ đọc tin nhắn mà người gọi được phép xem rồi gửi cho dịch vụ AI (Google Gemini) (QĐ09). Khóa AI chỉ nằm ở backend; frontend không gọi thẳng dịch vụ AI. Bản tóm tắt **không được lưu**: mỗi lần gọi là một lần gọi AI mới, đóng màn hình là mất.

## 1. Nguồn tóm tắt

| `sourceType` | Nguồn |
| --- | --- |
| `GROUP_CHAT` | Kênh tin nhắn chung của nhóm ([messages.md](messages.md)) |
| `THREAD` | Phản hồi trong thread của một tài nguyên hoặc nhiệm vụ ([threads.md](threads.md)), chọn bằng `targetType` và `targetId`. `RESOURCE` id 5 và `TASK` id 5 là hai thread khác nhau; không lẫn tin nhắn kênh nhóm. |

Ví dụ tóm tắt thread của tài nguyên id `12`:

```json
{
  "sourceType": "THREAD",
  "targetType": "RESOURCE",
  "targetId": 12,
  "limit": 50
}
```

## 2. Dữ liệu gửi lên

`POST /api/groups/{groupId}/ai/summaries` với header `Content-Type: application/json`.

```json
{
  "sourceType": "GROUP_CHAT",
  "limit": 50,
  "from": "2026-12-16T00:00:00+07:00"
}
```

| Trường | Quy tắc |
| --- | --- |
| `sourceType` | Bắt buộc, `"GROUP_CHAT"` hoặc `"THREAD"` (mục 1). |
| `targetType` | `"RESOURCE"` hoặc `"TASK"`, phân biệt hoa/thường. Bắt buộc với `THREAD`. Với `GROUP_CHAT` thì không gửi hoặc gửi `null`. |
| `targetId` | Số nguyên lớn hơn `0`: id tài nguyên hoặc nhiệm vụ thuộc nhóm. Bắt buộc với `THREAD`. Với `GROUP_CHAT` thì không gửi hoặc gửi `null`. |
| `limit` | Tùy chọn, từ `1` đến `100`, mặc định `50`. Số tin nhắn **gần nhất** tối đa trong phạm vi. |
| `from`, `to` | Tùy chọn, chuỗi ISO 8601 **có múi giờ hoặc offset** (ví dụ `2026-12-16T00:00:00+07:00` hoặc `2026-12-15T17:00:00Z`). Chỉ lấy tin nhắn có `createdAt` trong `[from, to]`, tính cả hai đầu; không gửi đầu nào thì không giới hạn đầu đó. Gửi cả hai thì `from` không được sau `to`. |

- Backend lấy tối đa `limit` tin nhắn gần nhất trong phạm vi, xếp từ cũ đến mới, rồi gửi cho AI kèm họ tên người gửi và thời điểm gửi. Backend không nhận nội dung văn bản hay người gửi từ frontend.
- **Đủ nội dung để tóm tắt:** phạm vi phải có ít nhất `2` tin nhắn và tổng độ dài nội dung (sau khi bỏ khoảng trắng hai đầu, đếm bằng `String.length()`) ít nhất `50` ký tự. Không đủ thì trả `400 INSUFFICIENT_CONTENT` và **không** gọi AI.
- Dịch vụ AI thường trả lời trong vài giây. Backend chờ tối đa `AI_TIMEOUT` (mặc định 30 giây), quá thời gian thì trả `503`.

## 3. Response `200 OK`

```json
{
  "summary": "Nhóm thống nhất bố cục giao diện. Nam và Mai thống nhất khoảng cách 8px cho nút trong modal. Tuấn cập nhật lại file thiết kế trong ngày hôm nay.",
  "disclaimer": "Nội dung AI chỉ mang tính tham khảo và cần đối chiếu với trao đổi gốc của các thành viên.",
  "sourceType": "GROUP_CHAT",
  "targetType": null,
  "targetId": null,
  "messageCount": 4,
  "fromMessageAt": "2026-12-16T02:20:00Z",
  "toMessageAt": "2026-12-16T02:31:00Z",
  "generatedAt": "2026-12-16T02:35:12.481Z"
}
```

| Trường | Kiểu | Mô tả |
| --- | --- | --- |
| `summary` | chuỗi | Bản tóm tắt bằng tiếng Việt, không rỗng. Là văn bản thuần, có thể có xuống dòng: frontend hiển thị nguyên văn, giữ xuống dòng, không render HTML hay Markdown. |
| `disclaimer` | chuỗi | Lưu ý cố định ở ví dụ trên (QĐ09). Frontend luôn hiển thị cùng bản tóm tắt. |
| `sourceType` | chuỗi | Nguồn đã tóm tắt, giống dữ liệu gửi lên. |
| `targetType` | chuỗi hoặc `null` | `"RESOURCE"` hoặc `"TASK"` với `THREAD`; `null` với `GROUP_CHAT`. |
| `targetId` | số nguyên hoặc `null` | Id đối tượng gắn thread với `THREAD`; `null` với `GROUP_CHAT`. |
| `messageCount` | số nguyên | Số tin nhắn đã đưa vào tóm tắt (từ `2` đến `limit`). |
| `fromMessageAt` | chuỗi ISO 8601 (UTC) | Thời điểm gửi của tin nhắn cũ nhất đã đưa vào. |
| `toMessageAt` | chuỗi ISO 8601 (UTC) | Thời điểm gửi của tin nhắn mới nhất đã đưa vào. |
| `generatedAt` | chuỗi ISO 8601 (UTC) | Thời điểm backend nhận được bản tóm tắt. |

Trường có giá trị `null` vẫn có mặt trong response (mục 2 của [quy ước chung](conventions.md)).

## 4. Xử lý lỗi

API trả lỗi `application/problem+json` theo [quy ước chung](conventions.md).

| HTTP | `code` | Trường hợp |
| --- | --- | --- |
| 400 | `VALIDATION_ERROR` | Thiếu `sourceType` (`field` là `sourceType`); `GROUP_CHAT` kèm `targetType` hoặc `targetId` khác `null` (`field` là trường đó); `THREAD` thiếu `targetType` (`field` là `targetType`, `"Loại đối tượng không được để trống"`), thiếu `targetId` (`field` là `targetId`, `"Mã đối tượng không được để trống"`) hoặc `targetId <= 0` (`field` là `targetId`, `"Mã đối tượng phải lớn hơn 0"`); `limit` ngoài `[1, 100]` (`field` là `limit`); `from` sau `to` (`field` là `to`). Mỗi trường sai là một phần tử trong `errors`. |
| 400 | `BAD_REQUEST` | Body JSON hỏng; `sourceType` không thuộc danh sách hợp lệ ở mục 1; `targetType` khác `"RESOURCE"` và `"TASK"` (kể cả sai hoa/thường); `from`, `to` không phải chuỗi ISO 8601 có múi giờ hoặc offset; `limit`, `targetId` hoặc `groupId` không phải số. |
| 400 | `INSUFFICIENT_CONTENT` | Phạm vi có ít hơn `2` tin nhắn hoặc tổng độ dài dưới `50` ký tự. Không có trường `errors`. Frontend hiện `detail` và gợi ý chọn phạm vi rộng hơn. |
| 401 | `UNAUTHORIZED` | Thiếu JWT, JWT sai hoặc hết hạn. |
| 404 | `NOT_FOUND` | Nhóm không tồn tại hoặc người gọi không thuộc nhóm, kể cả vừa bị loại (`detail`: `"Không tìm thấy nhóm"`). Với `THREAD`: tài nguyên hoặc nhiệm vụ không tồn tại, đã bị xóa hoặc thuộc nhóm khác (`detail`: `"Không tìm thấy tài nguyên"` hoặc `"Không tìm thấy nhiệm vụ"`). |
| 415 | `UNSUPPORTED_MEDIA_TYPE` | Gửi với `Content-Type` khác `application/json`. |
| 502 | `EXTERNAL_SERVICE_ERROR` | Dịch vụ AI trả lỗi (kể cả khi hết hạn mức miễn phí) hoặc trả nội dung không dùng được (`detail`: `"Dịch vụ AI đang gặp lỗi, vui lòng thử lại sau"`). Gọi lại được. |
| 503 | `EXTERNAL_SERVICE_ERROR` | Dịch vụ AI quá thời gian chờ hoặc không kết nối được (`detail`: `"Dịch vụ AI không phản hồi, vui lòng thử lại sau"`). Gọi lại được. |
| 500 | `INTERNAL_ERROR` | Lỗi không lường trước ở backend. |

Thứ tự kiểm tra: `401` → `415` → lỗi đầu vào (`400 BAD_REQUEST`, `400 VALIDATION_ERROR`) → quyền trong nhóm, rồi đối tượng gắn thread với `THREAD` (`404`) → đủ nội dung (`400 INSUFFICIENT_CONTENT`) → gọi AI (`502`, `503`). Các lỗi trước bước gọi AI không tốn lượt gọi AI. Lỗi của dịch vụ AI không làm thay đổi dữ liệu và không ảnh hưởng tới nhắn tin.
