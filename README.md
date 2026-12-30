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
| `API_DOCS_ENABLED` | Không, mặc định `false` | Bật Swagger UI và đặc tả OpenAPI |
| `JWT_SECRET` | **Có**, ít nhất 32 byte | Khóa ký token đăng nhập (JWT) |
| `R2_ACCOUNT_ID`, `R2_ACCESS_KEY_ID`, `R2_SECRET_ACCESS_KEY`, `R2_BUCKET` | **Có**, cho phép đọc/ghi đối tượng trên bucket của môi trường | Cloudflare R2 |
| `AI_API_KEY`, `AI_MODEL` | **Có** | Dịch vụ AI tóm tắt (Google AI Studio) |
| `AI_BASE_URL`, `AI_TIMEOUT` | Không, mặc định `https://generativelanguage.googleapis.com` và `30s` | Địa chỉ Gemini API và thời gian chờ tối đa mỗi lần gọi AI |
| `INVITATION_TTL` | Không, mặc định `P7D` (7 ngày); nếu đặt phải là thời lượng dương theo ISO 8601 | Thời hạn lời mời vào nhóm |
| `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD` | Không. Để trống `MAIL_HOST` thì không gửi email; đã đặt thì phải có `MAIL_USERNAME` và `MAIL_PASSWORD`. `MAIL_PORT` từ 1 đến 65535, mặc định `587` | Gửi email qua SMTP có STARTTLS |
| `MAIL_FROM` | Không, mặc định dùng `MAIL_USERNAME` | Địa chỉ người gửi email |
| `FRONTEND_URL` | Không, mặc định `http://localhost:3000` | Địa chỉ gốc frontend để tạo liên kết trong email |
| `DEMO_SEED_ENABLED`, `DEMO_PASSWORD` | Không, mặc định tắt. `DEMO_PASSWORD` chỉ bắt buộc khi seed được bật | Tạo dữ liệu mẫu, xem [docs/du-lieu-mau.md](docs/du-lieu-mau.md) |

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

## Swagger UI và đặc tả OpenAPI

1. Đặt `API_DOCS_ENABLED=true` trong `.env` hoặc biến môi trường rồi khởi động lại backend. Nếu chạy cả backend bằng Docker Compose, chạy lại `docker compose --profile backend up -d --wait backend` để áp dụng biến.
2. Mở [Swagger UI](http://localhost:8080/swagger-ui). Chọn `POST /api/auth/login`, bấm **Try it out** rồi **Execute** với tài khoản test của môi trường này.
3. Sao chép giá trị `accessToken` trong response, mở **Authorize** và nhập token không kèm tiền tố `Bearer`. Sau đó chọn API muốn thử. Swagger giữ token trong trang hiện tại và xóa khi tải lại.
4. Mở [đặc tả OpenAPI 3.1 JSON](http://localhost:8080/v3/api-docs), hoặc xuất bản mới nhất bằng `curl.exe -fsS http://localhost:8080/v3/api-docs -o openapi.json` trên Windows (`curl` trên macOS/Linux). Tệp có thể mở bằng trình đọc OpenAPI 3.1. Hợp đồng chính thức của các phân hệ nằm trong [docs/api/](docs/api/).

**Try it out** gửi request đến chính backend đang phục vụ Swagger. Bấm **Execute** trên các API ghi có thể tạo hoặc sửa dữ liệu của môi trường đó. Dùng tài khoản và dữ liệu giả khi thử.

Tài liệu mặc định tắt. Đặt `API_DOCS_ENABLED=false` hoặc bỏ biến rồi khởi động lại để tắt. Xem [quy ước truy cập Swagger](docs/api/conventions.md#31-truy-cập-tài-liệu-swagger) để biết các đường dẫn và mã lỗi.

## Dữ liệu mẫu cho demo

Muốn có sẵn tài khoản, nhóm, tin nhắn, nhiệm vụ và cuộc họp để demo hoặc thử frontend, làm theo [docs/du-lieu-mau.md](docs/du-lieu-mau.md). Dữ liệu mẫu chỉ được tạo khi bật profile `demo` và đặt `DEMO_SEED_ENABLED=true`, trên CSDL demo riêng.

Môi trường triển khai thật phải chạy với profile `prod` (`SPRING_PROFILES_ACTIVE=prod`): profile này luôn chặn dữ liệu mẫu.

## Chạy test
- Lệnh: `.\mvnw test` (Windows) hoặc `./mvnw test`.
- **Cần Docker Desktop đang chạy.** Testcontainers tự bật một PostgreSQL 17 tạm cho mỗi lần chạy test và xóa nó khi xong, nên không cần `docker compose up`.
- Test cần cơ sở dữ liệu thì thêm `@Import(TestcontainersConfiguration.class)`, xem ví dụ ở `DatabaseMigrationTests`.

## Môi trường test chung

Server test chạy backend từ nhánh `main` để cả nhóm gọi thử các API đã merge mà không cần chạy backend trên máy mình. Đây là môi trường test trong lúc phát triển, chưa phải bản thử nghiệm cho người dùng theo PA01 mục 4.5.

- **Địa chỉ:** https://teamsync-backend-test.onrender.com. Kiểm tra: mở `/api/health`, thấy `{"status":"UP"}`. WebSocket/STOMP: `wss://teamsync-backend-test.onrender.com/ws`.
- **Frontend chạy trên máy gọi server test:** trong `.env.local` của repo frontend đặt `NEXT_PUBLIC_API_URL=https://teamsync-backend-test.onrender.com`, rồi tắt và chạy lại `pnpm dev`, vì Next.js chỉ đọc biến `NEXT_PUBLIC_*` lúc khởi động. Mở frontend ở đúng `http://localhost:3000`, vì server chỉ cho phép origin này và origin của bản frontend trên Vercel; mở bằng `http://127.0.0.1:3000` sẽ bị chặn CORS. Tài khoản và token của backend trên máy không dùng được ở server test: đăng ký tài khoản mới trên server test rồi đăng nhập lại.
- **Hạ tầng:** backend trên Render (gói Free, Web Service build từ `Dockerfile`, region Singapore); CSDL PostgreSQL 18 trên Neon (gói Free, region Singapore); tệp lưu ở bucket R2 riêng `teamsync-test`, không dùng chung bucket với máy dev.
- **Người quản lý tài khoản Render, Neon và Cloudflare R2:** Đặng Sang (GitHub `sangcotdo2407`). Cần đổi biến môi trường, xem log hay xóa làm lại CSDL thì báo người này.

### Quy ước dùng

- Server **chỉ deploy code đã merge vào `main`**: Render tự deploy sau mỗi lần merge, khi CI của commit đó xanh. Code của issue đang làm thì chạy trên máy mình như mục "Chạy dự án". Lý do: nếu deploy một nhánh có migration rồi lúc review sửa file migration đó, Flyway báo lệch checksum và backend trên server không khởi động được nữa.
- Server chạy đúng **1 instance**, vì simple broker STOMP nằm trong bộ nhớ: nhiều instance thì tin nhắn realtime không tới đủ người.
- Backend **ngủ sau 15 phút** không có request. Request đầu tiên sau đó phải chờ khoảng 2–3 phút để server khởi động lại, vì gói Free chỉ có 0,1 CPU. Gặp `502` thì chờ vài giây rồi gọi lại `/api/health` tới khi thấy `{"status":"UP"}`; quá 3 phút vẫn lỗi thì báo người quản lý. Trong lúc ngủ, bộ định thời nhắc deadline (#26) cũng không chạy. Neon tự ngủ sau 5 phút không dùng, lần kết nối đầu chậm thêm một chút.
- CSDL test **có thể bị xóa làm lại bất cứ lúc nào**. Chỉ nhập dữ liệu giả, không nhập thông tin cá nhân thật; email dùng dạng `ten@example.com`.
- Khóa và mật khẩu chỉ nằm trong mục Environment của service trên Render; không gửi qua chat nhóm, không ghi vào issue hay PR.

### Biến môi trường trên Render

Đặt theo bảng ở mục "Biến môi trường và file `.env`", với giá trị riêng của server test:

- **Bắt buộc:** `DB_URL` dạng `jdbc:postgresql://<host Neon>/neondb?sslmode=require` (host không có `-pooler`, tài khoản và mật khẩu không nhúng vào URL), `DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET` (khóa riêng, khác khóa ở máy dev), bốn biến `R2_*` (bucket `teamsync-test`, token chỉ có quyền trên bucket này), `AI_API_KEY`, `AI_MODEL`.
- `CORS_ALLOWED_ORIGINS` gồm `http://localhost:3000` (frontend chạy trên máy) và `https://teamsync-gamma-nine.vercel.app` (bản frontend trên Vercel, [teamsync-frontend#68](https://github.com/TeamSync-se/teamsync-frontend/issues/68)), cách nhau bằng dấu phẩy. Thêm origin khác thì nối vào; origin không có `/` ở cuối, không dùng `*`.
- `PORT=8080`: Render chuyển request vào cổng ghi trong biến `PORT`, phải khớp cổng 8080 của backend.
- **Biến tùy chọn** (`AI_BASE_URL`, `AI_TIMEOUT`, `NOTIFICATIONS_DEADLINE_SCAN_DELAY`, `INVITATION_TTL`): không tạo. Cần đổi thì đặt giá trị hợp lệ, không để chuỗi rỗng.
- **Swagger trên môi trường test** (tùy chọn, #64): người quản lý đặt `API_DOCS_ENABLED=true` trong **Environment** của service backend test trên Render để frontend thử gọi. Sau khi Render khởi động lại service, mở [Swagger của backend test](https://teamsync-backend-test.onrender.com/swagger-ui). Đặt lại `false` hoặc bỏ biến khi muốn tắt. Các API nghiệp vụ vẫn áp dụng quyền của từng người dùng.
- **Gửi email** (tùy chọn): không tạo các biến này thì server test không gửi email, mọi chức năng khác vẫn chạy. Muốn gửi được thì đặt `MAIL_HOST`, `MAIL_PORT=2525`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM` (địa chỉ gửi đã xác minh với dịch vụ SMTP) và `FRONTEND_URL=https://teamsync-gamma-nine.vercel.app`. Render gói Free chặn cổng 25, 465 và 587, nên phải dùng dịch vụ SMTP có cổng 2525 (ví dụ Brevo); Gmail không có cổng này.

Pull request thêm biến môi trường bắt buộc mới thì báo người quản lý thêm biến trên Render **trước khi merge**. Nếu không, bản deploy mới không khởi động được và Render báo deploy lỗi.

### Xem log và deploy lại

Trên dashboard Render, mở service `teamsync-backend-test`:

- **Logs:** log khởi động và log lỗi của backend. **Events:** lịch sử deploy và các lần khởi động lại. **Metrics:** RAM và CPU.
- Deploy lại bản mới nhất của `main`, ví dụ sau khi đổi biến môi trường: **Manual Deploy** → **Deploy latest commit**.
- Chỉ khởi động lại, không build lại: **Manual Deploy** → **Restart service**.

## Sao lưu và khôi phục cơ sở dữ liệu

Kế hoạch sao lưu định kỳ, phương án cho Neon (chính) và Docker Compose trên Linux (phụ), yêu cầu công cụ, mục tiêu RPO/RTO và hướng dẫn chạy [`scripts/backup-db.sh`](scripts/backup-db.sh) / [`scripts/restore-db.sh`](scripts/restore-db.sh) được mô tả tại [docs/sao-luu-khoi-phuc-csdl.md](docs/sao-luu-khoi-phuc-csdl.md).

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
