# teamwork-backend

[![CI](https://github.com/TeamSync-se/teamwork-backend/actions/workflows/ci.yml/badge.svg)](https://github.com/TeamSync-se/teamwork-backend/actions/workflows/ci.yml)

Backend for Online Team Collaboration System – Software Engineering Project

> **Thành viên mới:** đọc [docs/huong-dan-dong-gop.md](docs/huong-dan-dong-gop.md) trước khi làm issue đầu tiên. File đó thống nhất quy trình làm việc, quy ước code và cách dùng AI cho cả nhóm.

## Yêu cầu
- JDK 21
- Docker Desktop

## Biến môi trường và file `.env`

Khóa dịch vụ và cấu hình riêng của từng máy không ghi vào code hay `application.properties`; file này chỉ tham chiếu tên biến, ví dụ `${R2_BUCKET:}`.

- **Khi dev:** backend tự đọc file `.env` ở thư mục gốc dự án khi khởi động, không cần đặt biến trong terminal. Chuẩn bị file này:
  1. Copy file mẫu: `cp .env.example .env`. File `.env.example` liệt kê đủ các biến, có chú thích từng biến.
  2. Mở `.env` và điền giá trị thật: khóa dịch vụ ngoài nhận qua kênh nội bộ nhóm; `JWT_SECRET` tự tạo theo bước 2 của mục "Chạy dự án".
  3. **Không commit file `.env`**: file này đã nằm trong `.gitignore`.
- **Khi triển khai:** đặt biến môi trường của hệ thống. Biến hệ thống được ưu tiên hơn giá trị trong `.env`.

Lưu ý khi viết `.env`:
- Không bọc giá trị trong dấu nháy: `R2_BUCKET="abc"` sẽ lấy cả dấu nháy.
- Dòng bắt đầu bằng `#` là chú thích. Dấu `\` phải viết thành `\\`.
- Giá trị chỉ dùng ký tự ASCII (không dấu), vì backend đọc file theo bảng mã ISO-8859-1.
- Backend tìm `.env` ở thư mục đang chạy: chạy `mvnw` từ thư mục gốc; chạy bằng IDE thì đặt thư mục làm việc (working directory) của cấu hình chạy là thư mục gốc.
- Test cũng đọc `.env` nếu có, giống ứng dụng. Đổi `CORS_ALLOWED_ORIGINS` trong `.env` thì test CORS trên máy đó có thể không qua; CI không có `.env` nên không bị ảnh hưởng.

| Biến | Bắt buộc | Dùng cho |
|---|---|---|
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | Không, mặc định khớp `compose.yaml` | PostgreSQL |
| `CORS_ALLOWED_ORIGINS` | Không, mặc định `http://localhost:3000` | Origin frontend được gọi API |
| `JWT_SECRET` | **Có**, ít nhất 32 byte | Khóa ký token đăng nhập (JWT) |
| `R2_ACCOUNT_ID`, `R2_ACCESS_KEY_ID`, `R2_SECRET_ACCESS_KEY`, `R2_BUCKET` | **Có**, cho phép đọc/ghi đối tượng trên bucket của môi trường | Cloudflare R2 |
| `AI_API_KEY`, `AI_MODEL` | **Có** | Dịch vụ AI tóm tắt (Google AI Studio) |
| `AI_BASE_URL`, `AI_TIMEOUT` | Không, mặc định `https://generativelanguage.googleapis.com` và `30s` | Địa chỉ Gemini API và thời gian chờ tối đa mỗi lần gọi AI |
| `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD` | Chưa, cho tới khi làm tính năng gửi email; `MAIL_PORT` nếu đặt phải từ 1 đến 65535 | Email (SMTP) |

Biến bắt buộc mà thiếu, hoặc biến có giá trị sai, thì backend dừng ngay khi khởi động và ghi tên biến vào log; thông báo lỗi không chứa giá trị của khóa.

Nhà cung cấp và model AI nhóm chọn được ghi tại `.env.example` (`AI_MODEL`) và issue #2; khi đổi model cần cập nhật đồng bộ `.env` chia sẻ nội bộ của nhóm.

## Chạy dự án
1. Bật CSDL: `docker compose up -d`
2. Đặt `JWT_SECRET`, là khóa ký token đăng nhập: một chuỗi ngẫu nhiên dài ít nhất 32 byte, mỗi người tự tạo trên máy mình và không commit. Thiếu biến này thì backend báo lỗi và không khởi động.
   - Tạo khóa ngẫu nhiên 48 byte:
     - Windows (PowerShell): `$b = New-Object byte[] 48; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [Convert]::ToBase64String($b)`
     - macOS, Linux, Git Bash: `openssl rand -base64 48`
   - Ghi khóa vừa tạo vào file `.env` ở thư mục gốc dự án, một dòng dạng `JWT_SECRET=<khóa>`. Backend tự đọc file này khi khởi động; xem mục "Biến môi trường và file `.env`" bên trên.

   Đổi khóa thì mọi token đã phát hành hết hiệu lực, người dùng phải đăng nhập lại.
3. Điền bốn biến `R2_*` trong bảng trên, rồi chạy backend bằng `.\mvnw spring-boot:run` (Windows) hoặc `./mvnw spring-boot:run`.
4. Backend chạy ở http://localhost:8080. Flyway tự tạo bảng khi khởi động.
5. Kiểm tra: mở http://localhost:8080/api/health, thấy `{"status":"UP"}` là backend đã chạy.

`mvnw` tự chạy backend và test với múi giờ UTC. Chạy từ IDE (không qua `mvnw`) thì thêm `-Duser.timezone=UTC` vào VM options; thiếu cờ này, Windows đặt giờ Việt Nam sẽ báo lỗi `invalid value for parameter "TimeZone": "Asia/Saigon"` khi kết nối CSDL (#88).

Mặc định backend chỉ cho trang ở `http://localhost:3000` gọi API từ trình duyệt (CORS). Frontend chạy ở địa chỉ khác thì đặt biến môi trường `CORS_ALLOWED_ORIGINS` trước khi chạy backend, nhiều địa chỉ cách nhau bằng dấu phẩy, ví dụ `CORS_ALLOWED_ORIGINS=http://localhost:3000,http://localhost:3001`.

### Chạy trọn gói bằng Docker Compose

Mặc định `docker compose up -d` chỉ bật PostgreSQL để phục vụ phát triển hằng ngày; service `backend` nằm trong profile `backend` nên không tự chạy cùng.

Để chạy cả PostgreSQL và backend trong container, đặt `JWT_SECRET` và bốn biến `R2_*` ở bảng trên trong file `.env` hoặc môi trường của terminal, rồi chạy lệnh sau.

```bash
docker compose --profile backend up -d --build --wait
```

Lệnh trên sẽ build image backend, chờ PostgreSQL sẵn sàng, khởi động backend và đợi tới khi API kiểm tra sức khỏe phản hồi tốt (`healthy`).

- Kiểm tra: mở http://localhost:8080/api/health (hoặc `curl http://localhost:8080/api/health`), thấy `{"status":"UP"}` là cả PostgreSQL và backend đã chạy.
- Dừng các container: `docker compose --profile backend down` (không thêm `-v` để giữ dữ liệu CSDL).

## Chạy test
- Lệnh: `.\mvnw test` (Windows) hoặc `./mvnw test`.
- **Cần Docker Desktop đang chạy.** Testcontainers tự bật một PostgreSQL 17 tạm cho mỗi lần chạy test và xóa nó khi xong, nên không cần `docker compose up`.
- Test cần cơ sở dữ liệu thì thêm `@Import(TestcontainersConfiguration.class)`, xem ví dụ ở `DatabaseMigrationTests`.

## Quy trình làm việc với issue
- Danh sách yêu cầu nằm ở [docs/requirements/features.md](docs/requirements/features.md); mỗi dòng là một issue.
- Tài liệu đồ án đã nộp nằm cùng thư mục: [PA01](docs/requirements/PA01.md) (quy định nghiệp vụ), [PA02](docs/requirements/PA02.md) (Use Case, prototype), [PA03](docs/requirements/PA03.md) (kiến trúc, đặc tả CSDL).
- **Milestone 1:** yêu cầu bắt buộc `[B]`. **Milestone 3:** yêu cầu nâng cao `[N]`.
- Issue có nhãn `nen-tang` được ưu tiên làm trước.
- Issue có nhãn `chua-co-AC` chưa được bắt đầu: người nhận việc điền Acceptance Criteria, nhờ một thành viên khác đọc lại, rồi gỡ nhãn.
- Mục **Phụ thuộc** trong issue: *cứng* là phải xong trước mới chạy thử được; *mềm* là làm song song được, ghép sau.
- Issue mới tạo theo mẫu "Yêu cầu / tính năng" để giữ cùng một form.

## Quy trình pull request và review
- Nhánh `main` được bảo vệ: không push thẳng; mọi thay đổi đi qua pull request và cần **1 approve** của một thành viên khác.
- Mỗi issue làm trên một nhánh riêng, ví dụ `feature/8-dang-ky`. Mô tả PR ghi `Closes #số` để issue tự đóng khi merge.
- Người review đọc theo [docs/review-checklist.md](docs/review-checklist.md).
- Ai dùng Claude Code có thể gõ `/review-pr <số PR>` để được hỗ trợ đối chiếu Acceptance Criteria và checklist. Approve vẫn phải do người bấm.
