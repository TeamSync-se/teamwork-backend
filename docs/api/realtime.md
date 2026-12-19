# Hợp đồng Realtime (WebSocket / STOMP)

> Hợp đồng dùng chung cho các tính năng realtime (issue #17, #24, #26), theo [quy ước API chung](conventions.md).

## 1. Tổng quan

- **Chỉ để nhận:** STOMP chỉ dùng để đẩy dữ liệu mới từ backend xuống trình duyệt. Mọi thao tác gửi tin nhắn (`POST /api/groups/{groupId}/messages`) và tải lịch sử (`GET /api/groups/{groupId}/messages`) đi qua REST như [messages.md](messages.md); tương tự, gửi phản hồi thread (`POST /api/groups/{groupId}/thread-messages`) và tải lịch sử thread (`GET /api/groups/{groupId}/thread-messages`) đi qua REST như [threads.md](threads.md).
- **Lưu trước, phát sau:** Tin nhắn chỉ được đẩy qua STOMP sau khi giao dịch lưu vào CSDL đã commit thành công. Nếu việc đẩy qua broker gặp lỗi, `POST` vẫn trả `201 Created` và người dùng thấy tin khi tải lại lịch sử qua REST.
- **Giao thức:** WebSocket thuần theo chuẩn STOMP, **không dùng SockJS**. Phía frontend dùng thư viện `@stomp/stompjs`.

## 2. Kết nối

- **Địa chỉ:** `ws://<backend>/ws` (hoặc `wss://<backend>/ws` khi chạy HTTPS). Khi phát triển cục bộ: `ws://localhost:8080/ws`.
- **Origin:** Bước bắt tay HTTP kiểm tra header `Origin`; origin phải nằm trong cấu hình `CORS_ALLOWED_ORIGINS` (`app.cors.allowed-origins`), nếu không sẽ bị từ chối với `403 Forbidden`.
- **Xác thực:** Bước bắt tay HTTP tới `/ws` không cần token. Client gửi token trong header của khung `CONNECT`:

  ```
  Authorization: Bearer <accessToken>
  ```

- **Heartbeat:** Server cấu hình heartbeat `10000,10000` (10 giây gửi, 10 giây nhận, đơn vị mili-giây).
- **Vòng đời token trên kết nối:** Token chỉ được kiểm tra một lần lúc `CONNECT`. Nếu token hết hạn trong khi kết nối đang sống, kết nối **không** bị cắt; khi kết nối lại, client phải dùng token còn hạn (hệ thống không có refresh token, hết hạn thì đăng nhập lại theo [auth.md](auth.md)).

## 3. Kênh đăng ký

Client chỉ được `SUBSCRIBE` vào các đích khớp đúng hợp đồng dưới đây. Backend **không** nhận ký tự đại diện (`*`, `**`, `{id}`...).

| Đích (`destination`) | Ai được đăng ký | Nội dung khung `MESSAGE` |
| --- | --- | --- |
| `/topic/groups/{groupId}/messages` | Thành viên hiện tại của nhóm `{groupId}` (`groupId` là số nguyên dương) | Một tin nhắn đúng cấu trúc mục "Cấu trúc một tin nhắn" của [messages.md](messages.md), không bọc thêm. |
| `/topic/groups/{groupId}/thread-messages` | Thành viên hiện tại của nhóm `{groupId}` (`groupId` là số nguyên dương) | Một phản hồi thread đúng cấu trúc mục "Cấu trúc một phản hồi" của [threads.md](threads.md), không bọc thêm. |
| `/user/queue/notifications` | Chính người dùng đã đăng nhập | Một thông báo cá nhân đủ chín trường theo [notifications.md](notifications.md) mục 2, không bọc thêm. |

- Mọi đích ngoài danh sách trên (ví dụ `/topic/groups`, `/topic/**`, `/queue/**` trực tiếp) đều bị từ chối.

## 4. Người gửi và chống trùng lặp

- Khi thành viên gửi tin nhắn qua `POST /api/groups/{groupId}/messages` (hoặc phản hồi thread qua `POST /api/groups/{groupId}/thread-messages`), nếu người đó đang `SUBSCRIBE` kênh tương ứng (`/topic/groups/{groupId}/messages` hoặc `/topic/groups/{groupId}/thread-messages`) thì **vẫn nhận lại** dữ liệu của chính mình qua STOMP.
- Frontend loại bỏ trùng lặp theo `id` giữa dữ liệu nhận từ response `POST`, khung nhận từ STOMP, và lịch sử tải từ `GET`. Với kênh `/topic/groups/{groupId}/thread-messages`, mọi thread trong cùng nhóm dùng chung một kênh nên frontend phải lọc theo cả `targetType` và `targetId` để đưa vào đúng luồng đang mở.

## 5. Khi thành viên bị loại khỏi nhóm

- Trước mỗi lần đẩy khung `MESSAGE` tới `/topic/groups/{groupId}/...`, backend kiểm tra lại người nhận còn là thành viên của nhóm hay không.
- Nếu người dùng vừa bị loại khỏi nhóm (xem mục 6 của [groups.md](groups.md)), họ **ngừng nhận tin ngay lập tức** dù kết nối STOMP và phiên đăng ký cũ vẫn còn sống.

## 6. Lỗi (`ERROR`)

Khi khung STOMP từ client bị từ chối, server trả về khung `ERROR` với:
- Header `message`: mã lỗi cố định (cùng bộ mã với REST).
- Body (`text/plain; charset=utf-8`): thông điệp tiếng Việt để ghi log hoặc hiển thị khi cần.

| Tình huống | Header `message` | Ý nghĩa |
| --- | --- | --- |
| `CONNECT` thiếu header `Authorization`, sai định dạng, JWT không hợp lệ hoặc đã hết hạn | `UNAUTHORIZED` | Token không hợp lệ hoặc đã hết hạn; cần đăng nhập lại. |
| Mọi `SUBSCRIBE` bị từ chối (không phải thành viên, nhóm không tồn tại, `groupId` không phải số, có ký tự đại diện, hoặc đích ngoài hợp đồng) | `NOT_FOUND` | Dùng **cùng một** thông điệp chung (`"Không tìm thấy nhóm"`), không tiết lộ nhóm có tồn tại hay không. |
| Mọi khung `SEND` (tới `/app/**`, `/topic/**`, `/queue/**`, `/user/**`) | `BAD_REQUEST` | Backend từ chối mọi khung `SEND` vì việc gửi dữ liệu đi qua REST. |
| Lỗi không lường trước ở server khi xử lý khung từ client | `INTERNAL_ERROR` | Thông điệp chung, không lộ chi tiết nội bộ. |

> **Lưu ý:** Theo đặc tả STOMP, server **đóng kết nối ngay sau khi gửi khung `ERROR`**, nên mọi kênh đã `SUBSCRIBE` trên kết nối đó đều bị mất.

## 7. Hướng dẫn frontend khi kết nối lại

1. **Dùng token còn hạn:** Luôn lấy `accessToken` hiện tại còn hạn trước khi `CONNECT`.
2. **Gặp `UNAUTHORIZED`:** Xóa token và chuyển người dùng về trang Đăng nhập (tương tự `401` ở REST).
3. **Gặp `NOT_FOUND` ở `SUBSCRIBE`:** Kết nối sẽ bị đóng; khi tự kết nối lại, **không** đăng ký lại kênh vừa bị từ chối (ví dụ người dùng vừa bị loại khỏi nhóm) để tránh vòng lặp lỗi.
4. **Chỉ đăng ký kênh cần thiết:** Chỉ `SUBSCRIBE` kênh của nhóm đang mở (và `/user/queue/notifications` khi cần); hủy đăng ký khi rời màn hình nhóm.
5. **Đồng bộ sau khi nối lại:** Sau khi kết nối lại thành công, gọi lại `GET /api/groups/{groupId}/messages?page=0&size=20` để lấy các tin có thể đã phát trong lúc mất kết nối; nếu đang mở một thread, gọi thêm `GET /api/groups/{groupId}/thread-messages?targetType=<RESOURCE|TASK>&targetId=<id>&page=0&size=20` để lấy các phản hồi mới nhất, rồi ghép và bỏ trùng theo `id`.

## 8. Giới hạn hiện tại

Thông báo cá nhân chỉ được phát sau khi lưu thành công và kiểm tra lại người nhận còn thuộc nhóm nguồn. Khi kết nối lại, gọi `GET /api/notifications` và làm mới số chưa đọc theo [notifications.md](notifications.md) mục 7. Đồng bộ trạng thái đọc qua REST.

- Backend chạy trên một máy chủ với **simple broker trong bộ nhớ** (chưa dùng broker ngoài như RabbitMQ/Redis).
- Tin nhắn được phát trong khoảng thời gian client mất kết nối không được broker lưu đệm hay gửi lại qua STOMP; client lấy lại qua REST như mục 7.
- Mỗi lần đẩy tin vào kênh nhóm, backend kiểm tra lại quyền thành viên một lần cho mỗi người nhận đang kết nối (chấp nhận được với quy mô nhóm nhỏ của dự án).
