# Hợp đồng API Web Push trên trình duyệt

> **Hiệu lực:** khi được merge vào `main`. Muốn thay đổi thì mở pull request theo [mục 8 của quy ước API chung](conventions.md#8-thay-đổi-hợp-đồng).
>
> **Phạm vi:** [BE #39](https://github.com/TeamSync-se/teamwork-backend/issues/39), FR-16, UC12 và PA02 mục 3.1. Web Push bổ sung một kênh gửi cho thông báo đã lưu theo [hợp đồng #26](notifications.md).

| API | Mục đích | Thành công |
| --- | --- | --- |
| `GET /api/web-push/config` | Lấy trạng thái Web Push và khóa công khai VAPID | `200 OK` |
| `POST /api/web-push/subscriptions` | Đăng ký hoặc cập nhật subscription của trình duyệt | `201 Created` khi tạo mới, `200 OK` khi đăng ký lại |
| `DELETE /api/web-push/subscriptions/{subscriptionId}` | Xóa một subscription của người gọi | `204 No Content` |

Cả ba API dùng `Authorization: Bearer <accessToken>` theo [quy ước API chung](conventions.md). Backend lấy tài khoản từ JWT. Frontend chỉ cần gửi dữ liệu subscription và dùng `subscriptionId` do backend trả về khi hủy.

## 1. Lấy cấu hình

`GET /api/web-push/config` trả `200 OK` với hai trường:

```json
{
  "enabled": false,
  "publicKey": null
}
```

Khi `enabled: true`, `publicKey` là khóa công khai VAPID được mã hóa base64url để frontend chuyển thành `applicationServerKey` khi gọi `PushManager.subscribe()`. Khi `enabled: false`, frontend dừng đăng ký mới. API hủy vẫn hoạt động.

## 2. Đăng ký hoặc cập nhật subscription

`POST /api/web-push/subscriptions` nhận JSON theo cấu trúc `PushSubscription.toJSON()` của trình duyệt. Các giá trị khóa dưới đây là ký hiệu minh họa cấu trúc.

```json
{
  "endpoint": "https://fcm.googleapis.com/fcm/send/example",
  "expirationTime": null,
  "keys": {
    "p256dh": "<khóa-công-khai-của-subscription>",
    "auth": "<bí-mật-xác-thực-của-subscription>"
  }
}
```

| Trường | Quy tắc |
| --- | --- |
| `endpoint` | Bắt buộc. URL HTTPS dạng ASCII dài tối đa 2.048 ký tự, có hostname hợp lệ. Dùng cổng HTTPS mặc định hoặc `443`. Từ chối userinfo, fragment, địa chỉ IP dưới dạng trực tiếp, địa chỉ nội bộ và hostname ngoài allowlist. Giữ nguyên đường dẫn và query mà trình duyệt cung cấp. |
| `keys.p256dh` | Bắt buộc. Chuỗi base64url không padding, giải mã thành khóa công khai P-256 hợp lệ ở dạng không nén dài 65 byte. |
| `keys.auth` | Bắt buộc. Chuỗi base64url không padding, giải mã thành 16 byte. |
| `expirationTime` | Tùy chọn. Bỏ qua hoặc gửi `null` nghĩa là trình duyệt không cung cấp lúc hết hạn. Nếu có, gửi số nguyên milliseconds kể từ Unix epoch, nằm trong miền số nguyên an toàn của JavaScript và lớn hơn thời điểm hiện tại của backend. |

Backend kiểm tra dữ liệu trước khi lưu. Trong cả luồng đăng ký và luồng gửi, hostname được so khớp không phân biệt hoa thường. Mục `*.notify.windows.com` chỉ nhận tên miền con có ranh giới dấu chấm, ví dụ `wns2-example.notify.windows.com`. Tên miền gốc cần một mục chính xác riêng nếu muốn cho phép.

Bộ gửi chỉ được kết nối tới địa chỉ IPv4 hoặc IPv6 công khai đã kiểm tra cho hostname được phép. Chặn địa chỉ nội bộ, loopback, link-local và các địa chỉ không định tuyến công khai. Việc kiểm tra phải áp dụng cho đích kết nối thực tế của HTTP client. Tắt redirect và giữ nguyên kiểm tra chứng chỉ HTTPS theo hostname. Xem [hướng dẫn OWASP về xác thực đích kết nối](https://cheatsheetseries.owasp.org/cheatsheets/Server_Side_Request_Forgery_Prevention_Cheat_Sheet.html#domain-name).

Khóa định danh endpoint dùng scheme và hostname viết thường, quy cổng HTTPS ngầm định và `:443` về cùng một giá trị, giữ nguyên path và query. Ví dụ `https://FCM.googleapis.com:443/fcm/send/example` và `https://fcm.googleapis.com/fcm/send/example` có cùng khóa định danh. Không đổi chữ hoa/thường của path hoặc query, không giải mã các ký tự escape và không sắp xếp lại query. Khi gửi, tiếp tục dùng URL subscription do trình duyệt cung cấp.

Ràng buộc duy nhất tại CSDL áp dụng toàn hệ thống trên khóa endpoint đã chuẩn hóa, kể cả với yêu cầu đồng thời. Đăng ký lại cùng tài khoản và cùng khóa endpoint trả cùng ID. Chỉ đổi phiên bản đăng ký khi khóa subscription hoặc hạn dùng thực sự thay đổi. Nếu khóa endpoint đã thuộc tài khoản khác, trả `409 PUSH_SUBSCRIPTION_CONFLICT`.

Response `201` hoặc `200` có cùng cấu trúc:

```json
{ "id": 17 }
```

Frontend lưu `id` qua tải lại trang, theo tài khoản đăng nhập và scope của Service Worker trên trình duyệt hiện tại. Khi hủy, chỉ đọc ID đã lưu cho đúng tài khoản và scope. Không cần lưu thêm endpoint hoặc khóa subscription vào bộ nhớ của ứng dụng để thực hiện thao tác hủy. API chỉ trả `id`.

## 3. Hủy subscription

`DELETE /api/web-push/subscriptions/{subscriptionId}` xóa bản ghi thuộc người gọi và trả `204 No Content`. Thiết bị khác của cùng người dùng tiếp tục nhận theo subscription riêng. ID không tồn tại, thuộc người khác hoặc đã xóa đều trả `404 NOT_FOUND` với cùng thông báo.

Khi người dùng tắt nhận thông báo hoặc đăng xuất, frontend thực hiện các bước sau:

1. Nếu còn JWT và có ID đã lưu cho đúng tài khoản và scope, gọi `DELETE`. Khi nhận `204` hoặc `404`, xóa ID đã lưu. Với lỗi khác, có thể giữ ID dưới đúng tài khoản và scope để thử hủy lại khi người đó có phiên hợp lệ. Backend không tự nhận biết khi frontend xóa token. Chỉ xóa token không hủy Web Push.
2. Hủy subscription trong trình duyệt kể cả khi thiếu ID, JWT đã hết hạn hoặc `DELETE` gặp lỗi. Nếu thao tác hủy báo lỗi hoặc trả `false`, đọc lại `getSubscription()` để xác định trình duyệt còn subscription hay đã hủy. Nếu subscription còn tồn tại, báo chưa hủy được ở trình duyệt.
3. Nếu mất ID, xử lý bằng cách hủy ở trình duyệt ngay cả khi Web Push đang tắt. Không gọi `POST` để tạo đăng ký chỉ nhằm lấy lại ID đem đi hủy. Nếu chưa xác nhận được việc xóa phía backend, bản ghi có thể còn trong CSDL cho tới khi backend nhận phản hồi cho biết endpoint hết hiệu lực ở mục 5.

Khi đổi tài khoản, frontend không dùng subscription cũ để tiếp tục nhận thông báo. Nếu gặp `409 PUSH_SUBSCRIPTION_CONFLICT`, frontend hủy subscription trong trình duyệt, tạo subscription mới với endpoint mới rồi đăng ký lại. Nếu chưa hủy được hoặc trình duyệt chưa cấp endpoint mới, dừng lần đăng ký và cho người dùng thử lại. Backend giữ quyền sở hữu cũ và dọn bản ghi cũ khi dịch vụ Push xác nhận endpoint hết hiệu lực.

## 4. Lỗi API

Mọi lỗi dùng `application/problem+json` theo [quy ước chung](conventions.md#5-định-dạng-lỗi). Chỉ `VALIDATION_ERROR` có `errors`, với tên trường chẳng hạn `endpoint`, `keys.p256dh`, `keys.auth` hoặc `expirationTime`. Nội dung lỗi và log không chứa endpoint đầy đủ, khóa subscription hoặc private key.

| HTTP | `code` | Khi nào |
| --- | --- | --- |
| `401` | `UNAUTHORIZED` | Thiếu, sai hoặc hết hạn JWT. |
| `400` | `BAD_REQUEST` | JSON hỏng, kiểu JSON không đúng cấu trúc request hoặc `subscriptionId` không đọc được thành số nguyên. |
| `400` | `VALIDATION_ERROR` | Dữ liệu subscription thiếu trường bắt buộc hoặc không đạt quy tắc ở mục 2. |
| `404` | `NOT_FOUND` | Khi hủy, ID không tồn tại hoặc không thuộc tài khoản gọi API. |
| `409` | `PUSH_SUBSCRIPTION_CONFLICT` | Endpoint đã thuộc tài khoản khác. Response không tiết lộ chủ sở hữu. |
| `503` | `WEB_PUSH_DISABLED` | Đăng ký/cập nhật subscription khi kênh Web Push đang tắt. |

Thứ tự xử lý đề xuất cho `POST` là xác thực → đọc JSON → kiểm tra Web Push có bật → kiểm tra trường dữ liệu → kiểm tra xung đột. `GET` và `DELETE` phục vụ cả khi kênh gửi tắt.

## 5. Payload và giao nhận

Web Push dùng năm sự kiện `TASK_ASSIGNED`, `TASK_UPDATED`, `TASK_DEADLINE_SOON`, `MEETING_INVITED`, `MEETING_CONFIRMED` theo [hợp đồng thông báo trong ứng dụng](notifications.md#3-quy-tắc-phát-sinh-thông-báo). Nội dung và ID lấy từ bản ghi đã commit, bằng đúng giá trị REST/STOMP trả cho thông báo đó.

```json
{
  "id": 501,
  "groupId": 12,
  "type": "TASK_ASSIGNED",
  "targetType": "TASK",
  "targetId": 84,
  "content": "Bạn được giao nhiệm vụ “Hoàn thiện API thông báo” trong nhóm “Đồ án CNPM”.",
  "createdAt": "2026-12-18T08:30:00Z"
}
```

Frontend dùng `id` để nhận diện thông báo và dựng đường dẫn nội bộ từ `targetType`, `groupId`, `targetId`: `TASK` mở `/groups/{groupId}/tasks/{targetId}`, `MEETING` mở `/groups/{groupId}/meetings/{targetId}`. Giao dịch gửi/nhận Push không đổi trạng thái đọc. Khi cần đánh dấu đã đọc, frontend dùng API #26. Trang đích tiếp tục kiểm tra quyền riêng.

Sau khi thông báo commit, backend đưa việc gửi vào hàng chờ có giới hạn. Trước mỗi lần gửi, backend kiểm tra lại cờ bật, tư cách thành viên nhóm, chủ sở hữu, thời hạn và phiên bản subscription. Tác vụ bị bỏ qua nếu các điều kiện này không còn đạt khi kiểm tra. Mỗi tác vụ gửi một lần, không retry nội bộ. Lỗi gửi hoặc hàng chờ đầy không làm mất bản ghi thông báo, cản REST/STOMP hay ngăn việc xử lý những subscription khác đã được tiếp nhận. Khi bật lại hoặc khởi động lại, backend chỉ xử lý thông báo mới, không phát lại lịch sử.

| Kết quả từ dịch vụ Push | Xử lý |
| --- | --- |
| `2xx` | Dịch vụ đã trả lời thành công ở tầng HTTP. Kết quả này chưa xác nhận trình duyệt đã nhận hoặc hiển thị. |
| FCM trả `404` hoặc `410`. WNS trả `404`. | Xóa bản ghi nếu vẫn đúng ID và phiên bản đã dùng cho lần gửi. |
| WNS trả `410`. | Giữ subscription trong phiên bản này vì chưa có tín hiệu máy đọc được đã xác minh để phân biệt channel hết hạn và bên gửi bị chặn. |
| Timeout, lỗi mạng, `429`, `5xx`, lỗi xác thực/cấu hình hoặc phản hồi ngoài quy tắc dọn ở trên | Giữ subscription. Log thông tin chẩn đoán an toàn, tránh ghi URL, khóa hoặc body phản hồi từ dịch vụ ngoài. |

Quy tắc FCM chỉ áp dụng cho hostname chính xác `fcm.googleapis.com`. Quy tắc WNS chỉ áp dụng cho hostname khớp `*.notify.windows.com`. Hostname khác được thêm vào allowlist có thể được phép gửi, nhưng không kế thừa quy tắc xóa của FCM hoặc WNS. Muốn dọn thêm bằng `410` của WNS hoặc phản hồi của nhà cung cấp khác, cần xác minh tín hiệu hết hạn và bổ sung quy tắc kèm ca kiểm thử. Xem [mã phản hồi WNS](https://learn.microsoft.com/en-us/windows/apps/develop/notifications/push-notifications/push-request-response-headers#response-codes) và [RFC 8030 mục 7.3](https://www.rfc-editor.org/rfc/rfc8030.html#section-7.3).

Thông báo đang truyền hoặc đã được dịch vụ Push nhận có thể đến sau khi hủy đăng ký, đăng xuất hoặc mất quyền nhóm. Backend không cam kết thu hồi thông báo đã chuyển sang dịch vụ Push hoặc đã hiển thị trên thiết bị. TTL giới hạn thời gian giữ thông báo tại dịch vụ Push. REST vẫn là nguồn đồng bộ khi người dùng trở lại ứng dụng. Xem [RFC 8030 về TTL và thời hạn subscription](https://www.rfc-editor.org/rfc/rfc8030.html#section-5.2).

## 6. Cấu hình backend

Cấu hình đọc khi khởi động. Thay đổi có hiệu lực sau khi khởi động lại ứng dụng.

| Biến môi trường | Mặc định và quy tắc |
| --- | --- |
| `WEB_PUSH_ENABLED` | `false`. Khi tắt không cần bộ khóa VAPID và backend không gửi Push. |
| `WEB_PUSH_VAPID_PUBLIC_KEY` | Bắt buộc khi bật. Khóa công khai VAPID của ứng dụng, base64url. |
| `WEB_PUSH_VAPID_PRIVATE_KEY` | Bắt buộc khi bật. Khóa riêng tương ứng, chỉ cấu hình phía backend. |
| `WEB_PUSH_VAPID_SUBJECT` | Bắt buộc khi bật. URI liên hệ `mailto:` hoặc `https:` theo [RFC 8292](https://www.rfc-editor.org/rfc/rfc8292#section-2.1). |
| `WEB_PUSH_ALLOWED_HOSTS` | `fcm.googleapis.com,*.notify.windows.com`. Danh sách phân cách bằng dấu phẩy gồm hostname chính xác hoặc hậu tố dạng `*.`. |
| `WEB_PUSH_TIMEOUT` | `10s`. Giới hạn cho mỗi lần gửi, tính từ trước khi phân giải DNS đến khi nhận phản hồi HTTP. |
| `WEB_PUSH_TTL_SECONDS` | `300`. Số nguyên dương, tính theo giây và đưa vào header `TTL` của request gửi tới dịch vụ Push. |

Khi bật, cấu hình thiếu hoặc không hợp lệ làm ứng dụng báo lỗi lúc khởi động, chỉ nêu tên biến và lý do an toàn. Khi tắt, cấu hình và hoạt động của các kênh thông báo khác tiếp tục theo quy định riêng.

Khi chạy backend trực tiếp, cung cấp các biến trên cho tiến trình Java. Khi dùng profile `backend` trong Docker Compose, đặt các biến trong môi trường triển khai hoặc file `.env` dành cho Compose rồi khởi động lại backend. Không truyền cờ chẩn đoán `ECE_KEYLOG=1` của thư viện mã hóa cho tiến trình Web Push.

## 7. Phối hợp và nghiệm thu

1. FE dùng Service Worker trong HTTPS hoặc môi trường phát triển được trình duyệt coi là an toàn. Sau khi người dùng đồng ý, trình duyệt tạo subscription và FE đăng ký qua mục 2. Xem [Push API](https://developer.mozilla.org/en-US/docs/Web/API/Push_API) và [cấu trúc `PushSubscription.toJSON()`](https://developer.mozilla.org/en-US/docs/Web/API/PushSubscription/toJSON).
2. Kiểm thử backend dùng PostgreSQL và dịch vụ Push giả lập. Kiểm chứng cả năm sự kiện, commit/rollback, quyền trước khi gửi, thay đổi subscription đang chờ, các loại lỗi, TTL/timeout, hàng chờ đầy và hành vi REST/STOMP khi Web Push tắt hoặc gửi lỗi.

   | Ca cần kiểm chứng | Kết quả mong đợi |
   | --- | --- |
   | Đăng ký lặp cùng tài khoản bằng endpoint khác cách viết hostname hoặc cổng `443` | Cùng một ID và một bản ghi. Giữ phiên bản nếu khóa và hạn dùng không đổi. |
   | Hai tài khoản đăng ký đồng thời cùng khóa endpoint đã chuẩn hóa | Chỉ một tài khoản tạo được bản ghi. Yêu cầu còn lại nhận `409`, quyền sở hữu không bị chuyển. |
   | Hủy đúng chủ, hủy lặp và hủy khi Web Push đang tắt | Lần đầu `204`, lần lặp lại `404 NOT_FOUND`. Xóa vẫn hoạt động khi tắt. Subscription của thiết bị khác vẫn còn. |
   | Hostname trong allowlist nhưng đích kết nối thực tế không phải địa chỉ công khai. Hoặc dịch vụ hợp lệ trả redirect. | Không gửi đến đích bị chặn. Không theo redirect. Kiểm chứng bằng dịch vụ và dữ liệu mạng giả lập. |
   | Phản hồi hết hiệu lực đến sau khi người dùng cập nhật hoặc đăng ký lại | Chỉ dọn đúng phiên bản đã gửi. Bản đăng ký mới vẫn còn. |
   | FCM trả `404`/`410`, WNS trả `404`/`410` hoặc hostname chỉ có trong allowlist trả `404` | Dọn đúng bản ghi đối với FCM `404`/`410` và WNS `404`. Giữ bản ghi khi WNS trả `410` hoặc hostname bổ sung trả `404`. |

3. Khi có phần tích hợp FE, kiểm chứng trên Chrome và Edge máy tính bằng tài khoản thử và dữ liệu giả. Các ca gồm cho phép, nhận Push, mở đúng đích, tắt sau khi tải lại trang, tắt khi đã mất ID và backend đang tắt, đăng xuất khi JWT hết hạn và đổi tài khoản gặp `409`. Xác nhận FE không lấy ID của tài khoản cũ để hủy cho tài khoản mới. Ghi riêng kết quả backend gửi tới dịch vụ Push và kết quả thiết bị thực sự hiển thị.
