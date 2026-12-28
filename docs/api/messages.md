# API nhắn tin nhóm

| API | Mục đích | Màn hình |
| --- | --- | --- |
| `POST /api/groups/{groupId}/messages` | Gửi một tin nhắn mới vào nhóm | 3.1 |
| `GET /api/groups/{groupId}/messages` | Lấy lịch sử tin nhắn của nhóm theo trang | 3.1 |

Mọi API cần JWT của thành viên nhóm. Trưởng nhóm và thành viên thường có quyền như nhau: gửi tin nhắn và đọc toàn bộ lịch sử tin nhắn của nhóm (kể cả tin nhắn gửi trước khi người gọi tham gia nhóm). Người ngoài nhóm (kể cả thành viên vừa bị loại) nhận `404 Not Found`.

## Cấu trúc một tin nhắn

Đây là định nghĩa duy nhất của một tin nhắn; các issue #17 (realtime WebSocket, xem [realtime.md](realtime.md)) và #25 (tóm tắt AI) dùng lại cấu trúc này:

```json
{
  "id": 42,
  "groupId": 5,
  "content": "Tối nay 20h họp chốt đặc tả nhé cả nhóm.",
  "sender": {
    "id": 7,
    "fullName": "Nguyễn Minh Tuấn"
  },
  "createdAt": "2026-12-09T08:30:00Z"
}
```

| Trường | Kiểu | Mô tả |
| --- | --- | --- |
| `id` | số nguyên | Mã tin nhắn. |
| `groupId` | số nguyên | Mã nhóm chứa tin nhắn. |
| `content` | chuỗi | Nội dung văn bản thuần đã bỏ khoảng trắng hai đầu, giữ nguyên xuống dòng ở giữa. |
| `sender` | đối tượng | Người gửi (`id`, `fullName`), lấy từ JWT lúc gửi. Tin nhắn của người đã bị loại khỏi nhóm vẫn hiển thị đúng `sender`. |
| `createdAt` | chuỗi ISO 8601 (UTC) | Thời điểm tạo tin nhắn ở máy chủ. |

> **Hiển thị văn bản thuần:** `content` là văn bản thuần, không hỗ trợ HTML hay Markdown. Frontend hiển thị nguyên văn và thoát ký tự HTML (React mặc định đã thoát khi render text), không render HTML/Markdown.

## Gửi tin nhắn

`POST /api/groups/{groupId}/messages` với header `Content-Type: application/json` và JWT của thành viên nhóm.

```json
{
  "content": "Tối nay 20h họp chốt đặc tả nhé cả nhóm."
}
```

- Người gửi luôn lấy từ JWT; backend không nhận `senderId` từ body.
- **Quy tắc nội dung:** Backend gọi `String.strip()` để bỏ khoảng trắng hai đầu (giữ nguyên xuống dòng ở giữa) rồi kiểm tra bằng `String.length()`. Sau khi strip, độ dài phải từ `1` đến `2000` ký tự UTF-16 (lưu ý một emoji tính bằng `2` đơn vị `length()`).
- Thành công trả `201 Created` với cấu trúc một tin nhắn ở trên.

## Lịch sử tin nhắn

`GET /api/groups/{groupId}/messages`

| Tham số query | Quy tắc |
| --- | --- |
| `page` | Tùy chọn, số trang đếm từ `0`, mặc định `0`. |
| `size` | Tùy chọn, số tin nhắn mỗi trang, từ `1` đến `100`, mặc định `20`. |
| `q` | Tùy chọn. Chỉ lấy tin nhắn có `content` chứa chuỗi này; không phân biệt hoa thường, có phân biệt dấu (`"bao cao"` không ra `"báo cáo"`). Backend bỏ khoảng trắng hai đầu; bỏ qua hoặc gửi chuỗi trắng thì không lọc. `%`, `_`, `\` được hiểu là ký tự thường. |

Response `200 OK` theo dạng phân trang ở mục 7 của [quy ước chung](conventions.md). Nhóm chưa có tin nhắn, không có tin nào khớp `q`, hoặc `page` vượt quá tổng số trang trả `200 OK` với `"items": []`. Khi lọc theo `q`, `totalItems` và `totalPages` chỉ đếm các tin nhắn khớp (không khớp tin nào thì `"totalItems": 0`).

```json
{
  "items": [
    {
      "id": 42,
      "groupId": 5,
      "content": "Mới nhất đứng đầu trang 0",
      "sender": { "id": 7, "fullName": "Nguyễn Minh Tuấn" },
      "createdAt": "2026-12-09T08:30:00Z"
    }
  ],
  "page": 0,
  "size": 20,
  "totalItems": 1,
  "totalPages": 1
}
```

- **Thứ tự phân trang:** `page=0` chứa các tin nhắn mới nhất. Trong mỗi trang, `items` được sắp xếp **mới nhất trước** (`createdAt DESC, id DESC`).
- **Xử lý ở frontend:** Frontend đảo ngược `items` để hiển thị từ cũ đến mới trong khung chat (mới nhất ở dưới cùng), đồng thời loại bỏ trùng lặp theo `id` khi ghép trang cũ hơn hoặc khi kết hợp với tin nhắn realtime. Khi người dùng gõ tìm kiếm, frontend nên chờ người dùng ngừng gõ rồi mới gọi, đưa `page` về `0` khi `q` thay đổi, và không chèn tin nhắn realtime (#17) vào kết quả đang lọc theo `q` (vì tin nhắn realtime không được lọc theo `q`).

## Luồng màn hình 3.1

1. Khi mở màn 3.1, frontend gọi `GET /api/groups/{groupId}/messages?page=0&size=20`, đảo ngược `items` và cuộn xuống cuối khung chat.
2. Khi người dùng cuộn lên đầu khung chat để xem tin cũ hơn, frontend gọi `page` tiếp theo (`page=1, 2, ...`), đảo ngược `items` và chèn lên đầu danh sách (bỏ trùng theo `id`).
3. Khi người dùng gửi tin nhắn, frontend gọi `POST /api/groups/{groupId}/messages`, nhận `201 Created` và thêm tin nhắn trả về vào cuối danh sách (bỏ trùng theo `id`).

## Xử lý lỗi

Hai API trả lỗi `application/problem+json` theo [quy ước chung](conventions.md).

| HTTP | `code` | Trường hợp |
| --- | --- | --- |
| 400 | `VALIDATION_ERROR` | `content` thiếu, `null`, rỗng hoặc chỉ toàn khoảng trắng (`"Tin nhắn không được để trống"`), hoặc dài hơn `2000` ký tự sau khi strip; `page < 0`, `size` ngoài `[1, 100]`, hoặc `q` chứa ký tự NUL (`%00`) (`field` là `content`, `page`, `size` hoặc `q`). |
| 400 | `BAD_REQUEST` | `groupId`, `page`, `size` không phải số, hoặc body JSON hỏng. |
| 401 | `UNAUTHORIZED` | Thiếu JWT, JWT sai hoặc hết hạn. |
| 404 | `NOT_FOUND` | Nhóm không tồn tại hoặc người gọi không thuộc nhóm, kể cả vừa bị loại (`detail`: `"Không tìm thấy nhóm"`). |
| 415 | `UNSUPPORTED_MEDIA_TYPE` | Gửi `POST` với `Content-Type` khác `application/json`. |
| 500 | `INTERNAL_ERROR` | Lỗi không lường trước ở backend. |

## Hàm nội bộ `findRecent` (cho issue #25)

`MessageService.findRecent(Long groupId, Long userId, Instant from, Instant to, int limit)` dùng nội bộ ở backend (không mở endpoint riêng):

- Kiểm tra quyền thành viên qua `GroupAccessService.requireMember(groupId, userId)` (người ngoài nhóm nhận `BusinessException` với mã `NOT_FOUND`).
- Lấy tối đa `limit` tin nhắn **gần nhất** của nhóm có `createdAt` nằm trong `[from, to]` (bao cả hai đầu; `null` nghĩa là không giới hạn đầu đó).
- Trả về `List<MessageResponse>` theo thứ tự **cũ → mới** (`createdAt ASC, id ASC`) để đưa thẳng vào ngữ cảnh tóm tắt. Caller (#25) tự kiểm tra `limit` trong khoảng `1..100`.
