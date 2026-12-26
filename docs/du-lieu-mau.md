# Dữ liệu mẫu cho demo

Bộ dữ liệu mẫu (#33) gồm tài khoản, nhóm, tin nhắn, nhiệm vụ, cuộc họp, phiếu bình chọn và lời mời, dùng để demo và để frontend có dữ liệu thử.

## 1. Khi nào seed chạy

Seed chỉ chạy khi có **đủ hai** điều kiện: bật Spring profile `demo` và đặt `DEMO_SEED_ENABLED=true`.

| Profile | `DEMO_SEED_ENABLED` | Kết quả |
|---|---|---|
| Không có `demo` | Bất kỳ | Không tạo dữ liệu, không cần `DEMO_PASSWORD` |
| `demo` | Không đặt hoặc `false` | Không tạo dữ liệu, không cần `DEMO_PASSWORD` |
| `demo` | `true` | Tạo dữ liệu nếu CSDL này chưa từng được seed |
| Có `prod`, kể cả kèm `demo` | `true` | Không tạo dữ liệu, log ghi rõ seed đã bị chặn |

**Môi trường triển khai thật phải dùng profile `prod`.** Seed chỉ dành cho CSDL phát triển hoặc demo riêng: trước khi chạy, kiểm tra `DB_URL` đang trỏ tới đúng CSDL đó.

| Biến | Ý nghĩa |
|---|---|
| `DEMO_SEED_ENABLED` | Bật seed, mặc định `false` |
| `DEMO_PASSWORD` | Mật khẩu chung của các tài khoản mẫu: 8–64 ký tự, không quá 72 byte UTF-8. Bắt buộc khi seed được bật; thiếu hoặc sai thì backend dừng trước khi ghi dữ liệu |

Các biến khởi động backend (`JWT_SECRET`, `R2_*`, `AI_*`) vẫn bắt buộc như bình thường, xem [README](../README.md). Seed không dùng tới R2 và AI.

## 2. Chạy lần đầu

Chuẩn bị `.env` như mục "Chạy dự án" của README và bật Docker Desktop. Các lệnh dưới đây dùng CSDL riêng `teamwork_demo` trong container PostgreSQL có sẵn, không đụng tới CSDL `teamwork` khi dev.

Đặt profile và các biến ngay trong terminal. `SPRING_PROFILES_ACTIVE` ghi trong `.env` không có tác dụng. Thay `<mật khẩu tự chọn>` bằng mật khẩu của bạn và không commit nó.

**Windows (PowerShell)**

```powershell
docker compose up -d --wait
docker compose exec postgres createdb -U teamwork teamwork_demo

$env:DB_URL = "jdbc:postgresql://localhost:5432/teamwork_demo"
$env:SPRING_PROFILES_ACTIVE = "demo"
$env:DEMO_SEED_ENABLED = "true"
$env:DEMO_PASSWORD = "<mật khẩu tự chọn>"
.\mvnw.cmd spring-boot:run
```

Các biến này còn hiệu lực tới khi đóng cửa sổ PowerShell; mở cửa sổ mới để chạy dev bình thường.

**Linux, macOS, Git Bash**

```bash
docker compose up -d --wait
docker compose exec postgres createdb -U teamwork teamwork_demo

DB_URL=jdbc:postgresql://localhost:5432/teamwork_demo \
SPRING_PROFILES_ACTIVE=demo \
DEMO_SEED_ENABLED=true \
DEMO_PASSWORD='<mật khẩu tự chọn>' \
./mvnw spring-boot:run
```

**Kết quả mong đợi:** log có dòng `Đã tạo bộ dữ liệu mẫu demo-v1`, và đăng nhập được bằng các tài khoản ở mục 3.

**Chạy lại** trên cùng CSDL thì log ghi `Bộ dữ liệu mẫu demo-v1 đã được tạo trước đó, bỏ qua`. Seed không tạo bản sao, không đổi mật khẩu, không dời ngày, và không phục hồi dữ liệu bạn đã sửa hoặc xóa.

**Nếu seed báo lỗi**, backend dừng và không có dữ liệu mẫu nào được ghi. Sửa nguyên nhân rồi chạy lại. Lỗi "các email dành cho bộ mẫu đã có trong CSDL" nghĩa là CSDL này đã có tài khoản hoặc lời mời dùng email ở mục 3: hãy chuyển sang CSDL demo riêng.

Khi demo nên để trống `MAIL_HOST`, vì địa chỉ `@demo.example.com` không nhận được thư.

## 3. Tài khoản

Mọi tài khoản dùng chung mật khẩu đã đặt ở `DEMO_PASSWORD`.

| Email | Đồ án Công nghệ phần mềm | Nghiên cứu thị trường | Dùng để kiểm tra |
|---|---|---|---|
| `an@demo.example.com` | LEADER | MEMBER | **Dashboard** ở cả hai nhóm; đã bình chọn |
| `binh@demo.example.com` | MEMBER | LEADER | Vai trò khác nhau theo nhóm; đã bình chọn |
| `chi@demo.example.com` | MEMBER | Không thuộc | **Chưa bình chọn**; bị chặn ở nhóm Nghiên cứu thị trường |
| `dung@demo.example.com` | Không thuộc | MEMBER | Bị chặn ở nhóm Đồ án Công nghệ phần mềm |
| `em@demo.example.com` | Có lời mời đang chờ | Không thuộc | **Chưa có nhóm**; nhận lời mời từ An |

## 4. Tình huống có sẵn

Ngày tính theo giờ Việt Nam, so với ngày seed.

**Nhóm Đồ án Công nghệ phần mềm**
- 25 tin nhắn: đủ hai trang với `size=20`.
- 4 nhiệm vụ: Chi đã xong một việc; Bình đang làm một việc, hạn sau 2 ngày; An có một việc hạn hôm nay và một việc hạn sau 7 ngày.
- Cuộc họp "Họp duyệt báo cáo tiến độ" đang bình chọn, 3 khung giờ sau 3, 4 và 5 ngày. An và Bình đã chọn, Chi chưa; khung thứ hai được gợi ý với 2 phiếu.
- Cuộc họp "Họp phân công công việc" đã chốt và đã kết thúc.

**Nhóm Nghiên cứu thị trường**
- 6 tin nhắn.
- 4 nhiệm vụ: An có một việc quá hạn 1 ngày và một việc hạn sau 10 ngày; Dũng đã xong một việc và có một việc hạn sau 5 ngày.
- Cuộc họp "Họp trình bày kết quả khảo sát" đã chốt, diễn ra sau 2 ngày, có liên kết họp. Liên kết mở trang chủ Google Meet, không phải một phòng họp có thật.

**Dashboard của An ngay sau khi seed**

| | Nhiệm vụ | Sắp đến hạn | Cuộc họp sắp tới |
|---|---|---|---|
| Tổng hợp | 4 | 2 | 2 |
| Lọc từng nhóm | 2 | 1 | 1 |

Bộ mẫu không có tài nguyên, thread hay thông báo. Vài phút sau khi backend chạy, bộ định thời tạo thông báo nhắc hạn như bình thường.

## 5. Demo lời mời

1. Đăng nhập bằng `em@demo.example.com` và xem Dashboard **trước khi** chấp nhận lời mời: cả ba khối đều trống.
2. Mở danh sách lời mời, chấp nhận lời mời vào nhóm Đồ án Công nghệ phần mềm.

Sau bước 2, Em là thành viên của nhóm và không còn là tài khoản chưa có nhóm. Chạy lại seed không đưa lời mời về trạng thái đang chờ; muốn demo lại thì tạo lại bộ mẫu theo mục 6.

## 6. Tạo lại bộ mẫu

Hạn nhiệm vụ và lịch họp cố định từ lúc seed, nên sẽ cũ dần. Lời mời của Em cũng hết hạn sau `INVITATION_TTL` (mặc định 7 ngày) kể từ lúc seed. Tạo lại CSDL demo để làm mới.

> **Lệnh này xóa toàn bộ dữ liệu trong `teamwork_demo`**, kể cả những gì bạn đã nhập thêm. Kiểm tra đúng tên CSDL trước khi chạy. Backend không bao giờ tự xóa dữ liệu.

Dừng backend, chạy hai lệnh sau (giống nhau trên mọi hệ điều hành), rồi khởi động lại backend như mục 2:

```
docker compose exec postgres dropdb -U teamwork teamwork_demo
docker compose exec postgres createdb -U teamwork teamwork_demo
```
