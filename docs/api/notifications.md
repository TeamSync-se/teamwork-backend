# Hợp đồng API — Thông báo trong ứng dụng (F3)

> **Trạng thái** — Nội dung và các quy ước bổ sung ở mục 9 đã được duyệt, chờ merge vào `main`.
> **Hiệu lực** — Sau khi được merge vào `main`. Thay đổi theo mục 8 của [quy ước API chung](conventions.md).
> **Issue backend** — [#26](https://github.com/TeamSync-se/teamwork-backend/issues/26). Tích hợp sự kiện nhiệm vụ #20–#22, cuộc họp #27/#30 và realtime #17.
> **Issue frontend** — [FE #21](https://github.com/TeamSync-se/teamsync-frontend/issues/21).
> **Truy vết** — FR-16, UC12, QĐ04, NFR-01, NFR-02, NFR-06, NFR-09. Dữ liệu theo PA03 mục 4.2.9.
> Xác thực, phân trang, thời điểm và định dạng lỗi theo [conventions.md](conventions.md). Kết nối STOMP theo [realtime.md](realtime.md).
> Những lựa chọn AC chưa quy định chi tiết đã được chốt tại mục 9.

| Phương thức và đường dẫn | Mục đích | Thành công |
|---|---|---|
| `GET /api/notifications` | Danh sách thông báo của người đăng nhập | `200 OK`, danh sách phân trang |
| `PATCH /api/notifications/{notificationId}/read` | Đánh dấu một thông báo đã đọc | `200 OK`, thông báo đã cập nhật |
| `PATCH /api/notifications/read-all` | Đánh dấu toàn bộ thông báo chưa đọc được phép truy cập | `200 OK`, `{ updatedCount }` |

## 1. Quy tắc chung

### Xác thực và phạm vi dữ liệu

- Cả ba API yêu cầu `Authorization: Bearer <accessToken>`. Danh tính người nhận lấy từ JWT.
- Danh sách gồm thông báo thuộc các nhóm mà người gọi hiện còn là thành viên, kể cả khi frontend đang mở một nhóm khác.
- Backend kiểm tra đồng thời người nhận và tư cách thành viên hiện tại khi đọc hoặc đánh dấu thông báo.
- Người đã rời hoặc bị loại khỏi nhóm không còn xem hay đánh dấu thông báo của nhóm đó. Khi truy cập một ID bị chặn, phản hồi giống thông báo không tồn tại.
- Client dùng ba đường dẫn và các tham số đã mô tả trong tài liệu này. Bộ lọc người nhận, lọc theo nhóm và API tạo thông báo thủ công nằm ngoài phạm vi #26.

### Thời điểm và nội dung

- `createdAt`, `readAt` là chuỗi ISO 8601 UTC có hậu tố `Z`, có thể chứa phần lẻ giây. Frontend hiển thị theo `Asia/Ho_Chi_Minh`.
- Thông báo mới có `isRead: false`, `readAt: null`. Thông báo đã đọc có `isRead: true` và `readAt` khác `null`.
- Nội dung `content` là văn bản tiếng Việt mô tả sự kiện đã xảy ra. Frontend hiển thị như văn bản và tạo đường dẫn từ các trường đích. Thời điểm ghi nhận dữ liệu sự kiện và thời điểm lưu bản ghi thông báo tuân theo mục 3.
- Thông báo đã lưu được giữ lại khi nhiệm vụ đổi trạng thái, đổi người phụ trách hoặc được gia hạn. Ví dụ thông báo nhắc hạn cũ vẫn có thể xuất hiện sau khi nhiệm vụ hoàn thành.
- Đánh dấu đã đọc cập nhật trạng thái của thông báo. Trang đích tiếp tục kiểm tra quyền riêng khi người dùng mở nhiệm vụ hoặc cuộc họp.

## 2. Cấu trúc một thông báo

Cấu trúc dùng chung cho phần tử danh sách và response đánh dấu một mục.

> **Payload STOMP** — Khi có thông báo mới, dùng cùng đối tượng chín trường dưới đây làm nội dung khung `MESSAGE`, xem mục 7 và mục 9.

```json
{
  "id": 501,
  "groupId": 12,
  "type": "TASK_ASSIGNED",
  "targetType": "TASK",
  "targetId": 84,
  "content": "Bạn được giao nhiệm vụ “Hoàn thiện API thông báo” trong nhóm “Đồ án CNPM”.",
  "isRead": false,
  "readAt": null,
  "createdAt": "2026-12-18T08:30:00Z"
}
```

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `id` | `number` nguyên | ID thông báo, dùng cho đánh dấu đã đọc và loại trùng sự kiện |
| `groupId` | `number` nguyên | Nhóm của thông báo và nguồn phát sinh |
| `type` | `string` | Một trong năm loại sự kiện ở mục 3 |
| `targetType` | `"TASK" \| "MEETING"` | Loại đối tượng đích |
| `targetId` | `number` nguyên | ID nhiệm vụ hoặc cuộc họp nguồn |
| `content` | `string` | Văn bản thông báo khác rỗng |
| `isRead` | `boolean` | Trạng thái đã đọc |
| `readAt` | `string \| null` | Thời điểm đánh dấu lần đầu, giữ `null` khi chưa đọc |
| `createdAt` | `string` | Thời điểm lưu thông báo |

Đủ cả chín trường trong response. Các ID dùng quy ước số nguyên chung của backend.

| `targetType` | `type` tương ứng | Đường dẫn frontend |
|---|---|---|
| `TASK` | `TASK_ASSIGNED`, `TASK_UPDATED`, `TASK_DEADLINE_SOON` | `/groups/{groupId}/tasks/{targetId}` |
| `MEETING` | `MEETING_INVITED`, `MEETING_CONFIRMED` | `/groups/{groupId}/meetings/{targetId}` |

Frontend kiểm tra loại đích và các ID trước khi dựng đường dẫn. Nếu đích không còn tồn tại hoặc người dùng mất quyền, trang đích xử lý `404`.

## 3. Quy tắc phát sinh thông báo

Mọi người nhận trong bảng dưới đây đều phải còn là thành viên của nhóm tại thời điểm tạo thông báo. Nguồn phải tồn tại và thuộc đúng nhóm. Với một sự kiện, danh sách người nhận được loại trùng.

| Loại | Thời điểm phát sinh | Người nhận và điều kiện |
|---|---|---|
| `TASK_ASSIGNED` | Tạo nhiệm vụ hoặc đổi sang người phụ trách mới | Người phụ trách mới, trừ trường hợp người thao tác tự giao cho mình. Gán lại đúng người đang phụ trách không sinh thông báo |
| `TASK_UPDATED` | Trạng thái thực sự đổi hoặc `dueDate` thực sự đổi | Người phụ trách nếu khác người thao tác. Người tạo nếu khác người thao tác và khác người phụ trách |
| `TASK_DEADLINE_SOON` | Bộ định thời phát hiện nhiệm vụ đủ điều kiện | Người phụ trách hiện tại còn trong nhóm. Mỗi người nhận và nhiệm vụ được nhắc tối đa một lần |
| `MEETING_INVITED` | Giao dịch tạo cuộc họp hoàn tất | Các thành viên được mời còn trong nhóm, trừ người tạo, theo [meetings.md](meetings.md) mục 3 |
| `MEETING_CONFIRMED` | Giao dịch chốt lịch thực sự hoàn tất | Các thành viên được mời còn trong nhóm, trừ người thực hiện chốt, theo [meetings.md](meetings.md) mục 8 |

### Nhiệm vụ

- Chỉ sửa `title` hoặc `description` không sinh `TASK_UPDATED`.
- Gửi lại đúng trạng thái hoặc đúng hạn chót đã lưu không sinh `TASK_UPDATED`.
- Một lần sửa vừa đổi hạn chót vừa sửa tiêu đề/mô tả tạo tối đa một thông báo cập nhật cho mỗi người nhận đủ điều kiện.
- Nếu người tạo và người phụ trách là cùng một người, họ nhận tối đa một thông báo cho một sự kiện cập nhật.
- Phân công lại chỉ tạo `TASK_ASSIGNED` cho người phụ trách mới đủ điều kiện theo bảng trên. Người phụ trách cũ không nằm trong danh sách nhận của sự kiện này.

### Nhắc deadline

- Ngày hiện tại lấy từ bean `Clock` chung theo `Asia/Ho_Chi_Minh`.
- Chọn nhiệm vụ có `status != DONE`, `dueDate >= hôm nay`, `dueDate <= hôm nay + 1 ngày` và người phụ trách hiện còn trong nhóm.
- Khoảng ngày bao gồm cả hai đầu. Nhiệm vụ quá hạn từ trước hôm nay không thuộc lượt nhắc này.
- Bản ghi nhắc hạn được chống trùng theo `(recipient_id, target_type, target_id, type)` với `type = TASK_DEADLINE_SOON`, kể cả khi nhiều lượt chạy cùng lúc.
- Đánh dấu đã đọc không làm nhiệm vụ được nhắc lại. Gia hạn nhiệm vụ đã được nhắc cũng không làm cùng người đó được nhắc lại.
- Nếu đổi người phụ trách, người mới có thể nhận một lần nhắc khi nhiệm vụ đủ điều kiện và chưa có thông báo nhắc cho cặp người nhận/nhiệm vụ đó.
- Việc nhắc được phát hiện theo chu kỳ. Chu kỳ mặc định được chốt ở mục 9.

### Giao dịch và tính nhất quán

- Dữ liệu mô tả sự kiện và danh sách người nhận dự kiến được ghi nhận từ lần thay đổi nghiệp vụ tương ứng. Khi xử lý sau commit, backend kiểm tra lại nguồn và tư cách thành viên của người nhận. Các thay đổi nghiệp vụ xảy ra sau đó không thay thế dữ liệu của sự kiện trước. Ví dụ phân công từ A sang B rồi từ B sang C tạo hai sự kiện riêng, mỗi sự kiện giữ đúng người được phân công tại lần thay đổi đó.
- Nguồn giao nhiệm vụ, cập nhật nhiệm vụ, tạo hoặc chốt cuộc họp phải commit thành công trước khi lưu thông báo trong giao dịch riêng. Giao dịch nguồn rollback thì không tạo thông báo.
- Chỉ phát STOMP sau khi bản ghi thông báo đã commit thành công.
- Lỗi phát STOMP hoặc người nhận ngoại tuyến vẫn giữ bản ghi để tải qua REST. Lỗi xử lý thông báo sau commit được ghi nhận phía backend và không đảo ngược nghiệp vụ đã hoàn tất.
- STOMP là kênh cập nhật khi kết nối đang sống. REST là nguồn để đồng bộ lại danh sách và trạng thái đọc.

## 4. Danh sách thông báo

`GET /api/notifications`

### Tham số truy vấn

| Tham số | Kiểu | Mặc định | Quy tắc |
|---|---|---|---|
| `page` | Số nguyên | `0` | Từ `0` trở lên, đếm trang từ `0` |
| `size` | Số nguyên | `20` | Từ `1` đến `100` |
| `isRead` | Boolean | Bỏ lọc | `true` chỉ lấy đã đọc, `false` chỉ lấy chưa đọc. “Tất cả” bỏ tham số này |

Quy ước đầu vào rỗng và cách biểu diễn boolean được chốt tại mục 9.

- Cả dữ liệu trong `items` và các số tổng đều áp dụng cùng điều kiện người nhận, tư cách thành viên và bộ lọc `isRead`.
- Thứ tự cố định theo `createdAt` giảm dần, rồi `id` giảm dần.
- Trang vượt phạm vi trả `200 OK` với `items: []`, giữ `page`/`size` đã yêu cầu và tổng số đúng.
- Khi không có mục thỏa điều kiện, `totalItems = 0`, `totalPages = 0`.
- Phân trang theo số trang. Khi có thông báo mới hoặc thay đổi trạng thái đọc giữa các lần tải, các mục có thể dịch trang. Frontend làm mới theo metadata mới và loại trùng theo `id` khi ghép dữ liệu.

### Thành công

`200 OK`, `Content-Type: application/json`.

```json
{
  "items": [
    {
      "id": 501,
      "groupId": 12,
      "type": "TASK_ASSIGNED",
      "targetType": "TASK",
      "targetId": 84,
      "content": "Bạn được giao nhiệm vụ “Hoàn thiện API thông báo” trong nhóm “Đồ án CNPM”.",
      "isRead": false,
      "readAt": null,
      "createdAt": "2026-12-18T08:30:00Z"
    }
  ],
  "page": 0,
  "size": 20,
  "totalItems": 1,
  "totalPages": 1
}
```

`GET /api/notifications?isRead=false&page=0&size=1` có thể dùng `totalItems` để lấy tổng số chưa đọc. Response không có trường `unreadCount` riêng.

### Lỗi

Thứ tự kiểm tra `401 → lỗi tham số 400`.

| HTTP | `code` | Khi nào | Frontend xử lý |
|---|---|---|---|
| 401 | `UNAUTHORIZED` | Thiếu, sai hoặc hết hạn token | Dọn phiên và chuyển về đăng nhập |
| 400 | `BAD_REQUEST` | `page`, `size`, `isRead` sai kiểu hoặc vượt khả năng biểu diễn của kiểu tham số | Hiện `detail`, kiểm tra lại tham số |
| 400 | `VALIDATION_ERROR` | `page < 0`, `size < 1`, `size > 100` | Hiện `detail`, dùng `errors[].field` là `page` hoặc `size` |

Người chưa tham gia nhóm nào hoặc đã rời tất cả nhóm nhận danh sách rỗng `200 OK`.

## 5. Đánh dấu một thông báo đã đọc

`PATCH /api/notifications/{notificationId}/read`

Request không có body. `notificationId` là ID của thông báo cần cập nhật.

### Thành công

`200 OK`, trả đối tượng mục 2.

- Nếu chưa đọc, đặt `isRead = true` và `readAt` theo `Clock` của backend.
- Nếu đã đọc, trả `200 OK` với `readAt` cũ. Giữ nguyên `createdAt` và nội dung.
- Khi hai yêu cầu cùng đánh dấu một mục, chỉ lần cập nhật đầu tiên chuyển từ chưa đọc sang đã đọc. Các lần sau giữ thời điểm đã lưu.
- Thông báo vẫn phải thuộc người gọi và nhóm mà người gọi hiện còn tham gia, kể cả khi trước đây đã đọc.

```json
{
  "id": 501,
  "groupId": 12,
  "type": "TASK_ASSIGNED",
  "targetType": "TASK",
  "targetId": 84,
  "content": "Bạn được giao nhiệm vụ “Hoàn thiện API thông báo” trong nhóm “Đồ án CNPM”.",
  "isRead": true,
  "readAt": "2026-12-18T08:35:12.123456Z",
  "createdAt": "2026-12-18T08:30:00Z"
}
```

### Lỗi

Thứ tự kiểm tra `401 → lỗi tham số 400 → 404`.

| HTTP | `code` | Khi nào | Frontend xử lý |
|---|---|---|---|
| 401 | `UNAUTHORIZED` | Thiếu, sai hoặc hết hạn token | Dọn phiên và chuyển về đăng nhập |
| 400 | `BAD_REQUEST` | `notificationId` sai kiểu hoặc ngoài phạm vi `Long` (số nguyên có dấu 64 bit) | Hiện `detail` |
| 404 | `NOT_FOUND` | ID không tồn tại (bao gồm `0` và số âm trong phạm vi `Long`), thuộc người khác hoặc thuộc nhóm người gọi không còn tham gia | Báo không thể truy cập và đồng bộ lại danh sách |

Cả ba trường hợp `404` dùng cùng `detail` là `"Không tìm thấy thông báo"`.

## 6. Đánh dấu tất cả đã đọc

`PATCH /api/notifications/read-all`

Request không có body hoặc tham số lọc.

### Thành công

`200 OK`.

```json
{
  "updatedCount": 7
}
```

- Cập nhật toàn bộ thông báo chưa đọc của người gọi thuộc các nhóm họ hiện còn tham gia, gồm các mục ngoài trang hoặc bộ lọc đang xem.
- `updatedCount` là số bản ghi thực sự chuyển từ chưa đọc sang đã đọc trong thao tác này.
- Các bản ghi đã đọc giữ nguyên `readAt`. Những bản ghi chuyển trạng thái trong cùng lượt có cùng thời điểm `readAt` lấy từ `Clock`.
- Nếu không có gì để cập nhật, kể cả người chưa tham gia nhóm nào, trả `{ "updatedCount": 0 }`.
- Thao tác đồng thời chỉ tính bản ghi mà mỗi lượt thực sự cập nhật, giữ thời điểm đọc đầu tiên.
- Thông báo mới đến đồng thời có thể nằm ngoài tập được cập nhật và tiếp tục chưa đọc. Frontend tải lại dữ liệu để biết số chưa đọc hiện tại, không suy ra số còn lại bằng phép trừ cục bộ.

### Lỗi

| HTTP | `code` | Khi nào | Frontend xử lý |
|---|---|---|---|
| 401 | `UNAUTHORIZED` | Thiếu, sai hoặc hết hạn token | Dọn phiên và chuyển về đăng nhập |

Lỗi mạng và lỗi máy chủ của cả ba API xử lý theo mục 8.

## 7. Thông báo realtime

### Kết nối và kênh

- Dùng kết nối STOMP được xác thực theo [realtime.md](realtime.md).
- Client `SUBSCRIBE /user/queue/notifications`.
- Backend định tuyến tới người nhận dựa trên danh tính đã xác thực.
- Trước khi phát, backend kiểm tra người nhận còn quyền trong nhóm của thông báo.
- Mỗi tài khoản có thể nhận cùng thông báo ở nhiều phiên kết nối của chính mình. Dữ liệu REST vẫn giới hạn theo người đăng nhập.

> **Payload STOMP** — Nội dung khung `MESSAGE` là một đối tượng thông báo ở mục 2, không bọc thêm, theo quy ước đã chốt tại mục 9.

### Đồng bộ phía frontend

- STOMP ở phạm vi #26 phát thông báo mới sau khi lưu. Đồng bộ trạng thái đọc qua response PATCH và tải lại REST.
- Khi nhận sự kiện, frontend loại trùng theo `id` và làm mới danh sách, metadata cùng tổng số chưa đọc nếu đang hiển thị.
- Thông báo mới có thể không khớp bộ lọc “Đã đọc”, vì vậy không chèn trực tiếp mọi sự kiện vào danh sách đang xem.
- Mất kết nối không xóa dữ liệu đã tải. Khi kết nối lại, gọi REST để lấy các thông báo đã lưu trong thời gian ngoại tuyến.
- Nếu cùng một thông báo đã được đọc qua REST, một sự kiện tạo đến muộn không được làm trạng thái trên giao diện quay về chưa đọc. Khi chưa xác định được thứ tự, đồng bộ lại từ REST.
- Đăng xuất hoặc đổi tài khoản phải dừng đăng ký và dọn dữ liệu phiên cũ theo AC FE #21.

## 8. Định dạng lỗi và luồng frontend

### Định dạng lỗi

Dùng `application/problem+json` theo [conventions.md](conventions.md) mục 5. `errors` chỉ có khi `code = VALIDATION_ERROR`.

```json
{
  "type": "about:blank",
  "title": "Bad Request",
  "status": 400,
  "detail": "Dữ liệu không hợp lệ",
  "instance": "/api/notifications",
  "code": "VALIDATION_ERROR",
  "timestamp": "2026-12-18T08:40:00Z",
  "errors": [
    {
      "field": "size",
      "message": "Số thông báo mỗi trang phải từ 1 đến 100"
    }
  ]
}
```

Các lỗi chuẩn như sai phương thức HTTP, lỗi máy chủ và response không có body áp dụng quy ước API chung. Với lỗi mạng hoặc `5xx`, frontend giữ trạng thái đã xác nhận gần nhất và hiển thị lỗi tiếng Việt để người dùng thử lại.

### Luồng chuông thông báo

1. Mở danh sách gọi GET, không tự đánh dấu đã đọc.
2. Chọn một mục chưa đọc gọi PATCH cho đúng ID. Khi thành công, dùng response để đồng bộ trạng thái rồi mở đích theo `groupId`, `targetType`, `targetId`.
3. Khi chọn mục đã đọc, có thể mở đích trực tiếp.
4. Sau khi đánh dấu một mục hoặc tất cả, làm mới các query liên quan. Trong bộ lọc “Chưa đọc”, mục đã đọc được loại khỏi kết quả sau khi đồng bộ.
5. Nếu trang đang xem vượt phạm vi sau cập nhật, chuyển về trang hợp lệ theo metadata.
6. PATCH thành công nhưng GET tải lại thất bại được báo là lỗi làm mới. Thao tác thử lại chỉ tải dữ liệu, không tự gửi lại PATCH.
7. PATCH một mục trả `404` thì báo mục không còn tồn tại hoặc không thể truy cập và làm mới danh sách.
8. Bố cục bảng nổi, bộ lọc, huy hiệu và cách mở đích khi PATCH lỗi được thống nhất ở FE #21.

### Phạm vi

- #26 gồm lưu, xem, đánh dấu thông báo trong ứng dụng, nhắc hạn nhiệm vụ và nối các sự kiện nhiệm vụ/cuộc họp hiện có.
- Email thuộc #34. Web Push thuộc #39. Frontend tạo thông báo trình duyệt, xin quyền, âm thanh và thiết kế giao diện riêng không thuộc hợp đồng backend này.

## 9. Các quy ước bổ sung đã chốt

| Nội dung | Quy ước | Căn cứ |
|---|---|---|
| Boolean và đầu vào rỗng | `isRead` chỉ nhận đúng chuỗi `true` hoặc `false`. `isRead=` trả `400 BAD_REQUEST`. Khi chọn “Tất cả”, FE bỏ tham số. `page=` và `size=` dùng mặc định như khi bỏ tham số | AC đã quy định true/false và lỗi sai kiểu, chưa quy định chuỗi rỗng |
| Chu kỳ scheduler | Chạy mỗi 5 phút, cấu hình qua property `app.notifications.deadline-scan-delay`, mặc định `PT5M` | Cụ thể hóa chu kỳ mặc định theo yêu cầu AC |
| Nội dung thông báo | Dùng tiếng Việt nêu sự kiện, tên nhiệm vụ/cuộc họp và tên nhóm. Ví dụ ở mục 2 là mẫu câu đã duyệt | PA03 yêu cầu đủ ngữ cảnh |
| Payload STOMP | Dùng đối tượng chín trường ở mục 2 làm nội dung khung `MESSAGE`, không bọc thêm | Cụ thể hóa cấu trúc thông báo đẩy qua kênh riêng theo yêu cầu AC |

Các quy ước trong bảng trên đã được duyệt cùng nội dung hợp đồng. Ví dụ JSON minh họa dữ liệu, frontend xử lý theo trường và mã lỗi.
