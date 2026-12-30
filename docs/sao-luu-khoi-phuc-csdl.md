# Kế hoạch sao lưu và khôi phục cơ sở dữ liệu (NFR-10)

Tài liệu này mô tả phạm vi dữ liệu, mục tiêu khôi phục, quy trình sao lưu định kỳ và quy trình khôi phục khi sự cố cho cơ sở dữ liệu PostgreSQL của `teamwork-backend` (issue #43, đáp ứng NFR-10 trong PA02 mục 3.2.2).

- **Phương án chính (môi trường thật hiện tại — #64):** PostgreSQL 18 trên **Neon**, kết hợp backend trên Render.
- **Phương án phụ (tự quản — PA01 mục 4.5, PA02 mục 2.4):** PostgreSQL 17 và backend chạy bằng **Docker Compose** trên máy chủ Linux tự quản.

Hai script dùng chung cho cả hai phương án:

- [`scripts/backup-db.sh`](../scripts/backup-db.sh) — sao lưu `schema public` sang tệp `custom` kèm `.sha256`.
- [`scripts/restore-db.sh`](../scripts/restore-db.sh) — kiểm tra tệp và khôi phục `schema public` trong một giao dịch duy nhất.

> **Một chế độ kết nối duy nhất:** cả hai script chỉ kết nối PostgreSQL qua biến môi trường chuẩn của `libpq` (`PGHOST`, `PGPORT`, `PGDATABASE`, `PGUSER`, `PGPASSWORD` hoặc `~/.pgpass`, `PGSSLMODE`). Không dùng `docker compose exec`, không chạy sao lưu tự động trên GitHub Actions, không có giao diện quản trị và không sao lưu bucket Cloudflare R2.

---

## 1. Mục tiêu và chỉ tiêu định lượng

| Chỉ tiêu | Giá trị mục tiêu | Ghi chú |
|---|---|---|
| **RPO** (mức mất dữ liệu tối đa) | **≤ 7 ngày** | Đạt được nhờ sao lưu ngoài Neon mỗi tuần 1 lần; với sự cố gần trên Neon có thể khôi phục sát thời điểm hơn trong cửa sổ lưu lịch sử của gói Neon đang dùng. |
| **RTO** (thời gian khôi phục tối đa) | **≤ 1 giờ** | Tính từ lúc bắt đầu xử lý sự cố đến khi `GET /api/health` trả `200 {"status":"UP"}` và kiểm tra xong dữ liệu cốt lõi. |
| **Thời gian lưu giữ mặc định** | **7 ngày** | Điều chỉnh qua biến `BACKUP_RETENTION_DAYS` (mặc định `7`, chỉ nhận số nguyên dương). |
| **Bản trước mỗi migration** | Giữ tới khi ổn định | Lưu riêng trong thư mục con (ví dụ `backups/pre-migration/`). Cơ chế xóa quá hạn chỉ quét cấp 1 (`-maxdepth 1`) của `BACKUP_DIR` nên không xóa thư mục con này. |

---

## 2. Phạm vi dữ liệu và đồng bộ với Cloudflare R2

### 2.1. Dữ liệu nằm trong bản sao lưu CSDL

Bản sao lưu xuất toàn bộ đối tượng và dữ liệu trong schema `public`:

- **13 bảng nghiệp vụ** theo [PA03 mục 4.2](requirements/PA03.md#muc-4-2):
  1. `users`
  2. `work_groups`
  3. `group_members`
  4. `invitations`
  5. `messages`
  6. `resources` (chỉ lưu metadata và `storage_key`, không chứa nội dung tệp)
  7. `thread_messages`
  8. `tasks`
  9. `notifications`
  10. `meetings`
  11. `meeting_time_slots`
  12. `meeting_participants`
  13. `meeting_votes`
- **Các bảng mở rộng sau PA03** trong `schema public` cũng tự động được sao lưu và khôi phục (ví dụ `web_push_subscriptions` từ #39).
- **Bảng lịch sử migration:** `flyway_schema_history`.
- Đầy đủ schema, chỉ mục, sequence, ràng buộc `CHECK`/`UNIQUE`/`FOREIGN KEY` (bao gồm khóa ngoại kép vòng `fk_meetings_confirmed_slot` giữa `meetings` và `meeting_time_slots`).

> **Giả định phạm vi schema:** toàn bộ đối tượng của TeamSync nằm trong schema `public` và hiện **chưa có đối tượng nào ở schema khác phụ thuộc vào bảng trong `public`**. Lưu ý theo tài liệu PostgreSQL: lệnh `DROP SCHEMA public CASCADE` sẽ gỡ cả các đối tượng ở schema khác nếu chúng phụ thuộc vào bảng trong `public` (ví dụ view hoặc khóa ngoại đặt ở schema riêng trên branch Neon). Nếu sau này bổ sung schema riêng, cần kiểm tra phụ thuộc liên schema trước khi khôi phục và luôn thử trên branch Neon mới trước.

### 2.2. Dữ liệu nằm ngoài phạm vi: Cloudflare R2

Tệp thật do người dùng tải lên (tài liệu, hình ảnh, tệp đính kèm) được lưu trên **Cloudflare R2**; bảng `resources` trong CSDL chỉ giữ thông tin mô tả và `storage_key` (NFR-03). Kế hoạch này **không** sao lưu bucket R2.

**Cách xử lý khi CSDL khôi phục về mốc cũ hơn trạng thái R2:**

- **Tệp mồ côi trên R2** (tệp được tải lên *sau* mốc sao lưu CSDL): không còn bản ghi tương ứng trong `resources` nên không bị truy cập qua API (Backend luôn kiểm tra quyền qua CSDL). Sau khi hệ thống ổn định, người quản lý có thể đối chiếu danh sách `storage_key` trong bảng `resources` với danh sách đối tượng trên bucket R2 để dọn các tệp mồ côi nếu cần.
- **Bản ghi trỏ tới tệp đã bị xóa trên R2** (tệp bị xóa thủ công sau mốc sao lưu): khi người dùng tải xuống, API sẽ báo lỗi không tìm thấy đối tượng trên R2. Cần ghi nhận và thông báo cho nhóm quản trị/người dùng liên quan; không tự xóa hàng loạt bản ghi khi chưa xác minh.

---

## 3. Yêu cầu công cụ và bảo mật (NFR-04)

### 3.1. Công cụ bắt buộc

- PostgreSQL client tools: `pg_dump`, `pg_restore` (cho sao lưu) và `pg_restore`, `psql` (cho khôi phục). Phiên bản phải **bằng hoặc mới hơn máy chủ PostgreSQL**:
  - **Neon (PostgreSQL 18):** client **≥ 18**.
  - **Docker Compose (PostgreSQL 17):** client **≥ 17** (mức tối thiểu script kiểm tra).
  - Dùng `pg_dump` cũ hơn máy chủ thì sao lưu dừng với lỗi `aborting because of server version mismatch`; khi đó đổi sang client đúng phiên bản. Xem phiên bản máy chủ bằng `SHOW server_version;`.
- Công cụ tính SHA-256: `sha256sum` (Linux, Git Bash, image `postgres`) hoặc `shasum` (macOS).
- Bash (`#!/usr/bin/env bash`).

### 3.2. Cách chạy trên Windows

Trên Windows, dùng một trong hai cách sau:

1. **Git Bash** (đã cài PostgreSQL client tools đúng phiên bản ở mục 3.1 — bản 18 nếu kết nối Neon — và thêm thư mục `bin` vào `PATH`). Script đã cấu hình `*.sh text eol=lf` trong `.gitattributes` để luôn chạy đúng định dạng dòng LF.
2. **Container `postgres`** (`postgres:18` cho Neon, `postgres:17` cho Docker Compose; không cần cài PostgreSQL client trên máy, chỉ cần Docker Desktop đang chạy).

   **Khối A — Kết nối Neon (phương án chính, `PGSSLMODE=require`, dùng host direct không có `-pooler`):**

   ```powershell
   # Nạp mật khẩu vào biến môi trường của phiên hiện tại (không ghi vào lệnh docker run)
   $sec = Read-Host -Prompt "PGPASSWORD" -AsSecureString
   $env:PGPASSWORD = [Net.NetworkCredential]::new('', $sec).Password

   # Sao lưu từ branch Neon hiện tại (lưu bản sao lưu ra thư mục NGOÀI repo)
   docker run --rm `
     -e PGHOST="<neon-direct-host-khong-pooler>" `
     -e PGPORT=5432 `
     -e PGDATABASE=neondb `
     -e PGUSER="<neon-user>" `
     -e PGSSLMODE=require `
     -e PGPASSWORD `
     -e BACKUP_DIR=/backups `
     -e BACKUP_RETENTION_DAYS=7 `
     -v "${PWD}/scripts:/scripts:ro" `
     -v "D:\teamwork-backups:/backups" `
     postgres:18 bash /scripts/backup-db.sh

   # Khôi phục thử vào branch Neon MỚI (trỏ đúng host/user của branch đích; thay tên tệp .dump tương ứng)
   docker run --rm `
     -e PGHOST="<new-neon-branch-direct-host>" `
     -e PGPORT=5432 `
     -e PGDATABASE=neondb `
     -e PGUSER="<new-neon-branch-user>" `
     -e PGSSLMODE=require `
     -e PGPASSWORD `
     -v "${PWD}/scripts:/scripts:ro" `
     -v "D:\teamwork-backups:/backups:ro" `
     postgres:18 bash /scripts/restore-db.sh --yes /backups/<ten-tep>.dump

   Remove-Item Env:PGPASSWORD
   ```

   **Khối B — Kết nối PostgreSQL của Docker Compose local (`compose.yaml`, qua `host.docker.internal:5432`):**

   ```powershell
   # Nạp mật khẩu vào biến môi trường của phiên hiện tại (không ghi vào lệnh docker run)
   $sec = Read-Host -Prompt "PGPASSWORD" -AsSecureString
   $env:PGPASSWORD = [Net.NetworkCredential]::new('', $sec).Password

   # Sao lưu (chạy từ thư mục gốc repo; lưu bản sao lưu ra thư mục NGOÀI repo)
   docker run --rm `
     -e PGHOST=host.docker.internal `
     -e PGPORT=5432 `
     -e PGDATABASE=teamwork `
     -e PGUSER=teamwork `
     -e PGSSLMODE=disable `
     -e PGPASSWORD `
     -e BACKUP_DIR=/backups `
     -e BACKUP_RETENTION_DAYS=7 `
     -v "${PWD}/scripts:/scripts:ro" `
     -v "D:\teamwork-backups:/backups" `
     postgres:17 bash /scripts/backup-db.sh

   # Khôi phục (thay tên tệp .dump tương ứng)
   docker run --rm `
     -e PGHOST=host.docker.internal `
     -e PGPORT=5432 `
     -e PGDATABASE=teamwork `
     -e PGUSER=teamwork `
     -e PGSSLMODE=disable `
     -e PGPASSWORD `
     -v "${PWD}/scripts:/scripts:ro" `
     -v "D:\teamwork-backups:/backups:ro" `
     postgres:17 bash /scripts/restore-db.sh --yes /backups/<ten-tep>.dump

   Remove-Item Env:PGPASSWORD
   ```

### 3.3. Quy tắc bảo mật (NFR-04)

- **Tuyệt đối không** lưu mật khẩu, host/chuỗi kết nối thật hay khóa dịch vụ trong script, tài liệu, `.env.example`, test hoặc mẫu `cron`.
- **Không** truyền mật khẩu qua đối số dòng lệnh (`--password`, URL chứa mật khẩu). Luôn dùng biến `PGPASSWORD` trong phiên tạm hoặc tệp `~/.pgpass` có quyền `0600`.
- Script không in giá trị `PGPASSWORD` ra stdout/stderr/log.
- Bản sao lưu chứa email và mã băm mật khẩu (`users.password_hash`), do đó:
  - Script tạo tệp `.dump` và `.sha256` với quyền `0600`.
  - `.gitignore` và `.dockerignore` đã loại trừ `backups/`, `*.dump`, `*.backup`, `*.sql.gz`.
  - **Không** commit, **không** gửi qua chat nhóm, issue, PR và **không** đưa lên GitHub Actions.

---

## 4. Phương án Neon (chính — Render + Neon #64)

Người quản lý tài khoản Render, Neon và Cloudflare R2 theo [README.md](../README.md) là **Đặng Sang** (GitHub `sangcotdo2407`).

### 4.1. Sự cố gần: khôi phục theo thời điểm trên Neon

Khi xảy ra thao tác nhầm hoặc hỏng dữ liệu trong thời gian gần:

1. Mở **Neon Console** → chọn project → kiểm tra **giới hạn cửa sổ khôi phục (Restore Window)** hiện hành của gói đang dùng (tại mục cài đặt dự án / lịch sử lưu trữ — **không mặc định một con số cố định** vì phụ thuộc chính sách và gói Neon tại thời điểm kiểm tra).
2. Sử dụng tính năng khôi phục theo thời điểm (**Point-in-Time Restore** / tạo **branch** từ mốc thời gian trước sự cố).
3. Khởi tạo branch mới thay vì ghi đè trực tiếp branch đang chạy để có thể kiểm tra an toàn trước.

### 4.2. Sao lưu định kỳ ngoài Neon

- **Tần suất:**
  - Định kỳ **1 lần mỗi tuần** (đáp ứng RPO ≤ 7 ngày).
  - **Trước mỗi lần merge PR có file migration Flyway mới** (lưu vào thư mục con riêng, ví dụ `pre-migration/`, giữ cho tới khi bản deploy chạy ổn định).
- **Người thực hiện:** người quản lý tài khoản Neon (theo `README.md`).
- **Công cụ:** PostgreSQL client **≥ 18**, vì Neon chạy PostgreSQL 18 (mục 3.1).
- **Kết nối:** dùng **host direct** của Neon (không dùng host có hậu tố `-pooler`) và bắt buộc `PGSSLMODE=require`.
- **Nơi lưu trữ:** thư mục ngoài repo trên máy người quản lý (ví dụ `~/teamwork-backups/` hoặc ổ riêng được bảo vệ). Không đồng bộ lên nơi công khai, không chia sẻ qua chat/issue/PR.

Ví dụ chạy trên Bash (Linux, macOS, Git Bash):

```bash
export PGHOST="<neon-direct-host-khong-pooler>"
export PGPORT="5432"
export PGDATABASE="neondb"
export PGUSER="<neon-user>"
export PGSSLMODE="require"
read -rsp "PGPASSWORD: " PGPASSWORD; echo
export PGPASSWORD

BACKUP_DIR="$HOME/teamwork-backups" BACKUP_RETENTION_DAYS=7 ./scripts/backup-db.sh

# Sao lưu trước migration (giữ riêng ngoài cơ chế xóa quá hạn cấp 1)
BACKUP_DIR="$HOME/teamwork-backups/pre-migration" ./scripts/backup-db.sh

unset PGPASSWORD
```

### 4.3. Khôi phục thử trước khi tác động branch đang chạy

Luôn kiểm thử bản sao lưu trước khi đụng branch chính hoặc đổi `DB_URL` trên Render:

1. Tạo một **branch Neon mới** (hoặc dựng một PostgreSQL 18 tạm trên máy cá nhân, cùng phiên bản với Neon).
2. Trỏ biến `PGHOST`, `PGPORT`, `PGDATABASE`, `PGUSER`, `PGPASSWORD`, `PGSSLMODE` tới branch Neon mới / DB tạm.
3. Chạy `./scripts/restore-db.sh --yes <duong-dan-tep>.dump`.
4. Kiểm tra số lượng bảng, dữ liệu nghiệp vụ, `flyway_schema_history` và ràng buộc `meetings <-> meeting_time_slots`.
5. Chỉ khi mọi kiểm tra đạt mới tiến hành khôi phục chính thức (hoặc trỏ `DB_URL` của Render sang branch đã khôi phục nếu áp dụng chiến lược đổi branch).

---

## 5. Phương án Docker Compose tự quản trên Linux (phụ)

Áp dụng khi tự triển khai bằng `compose.yaml` trên máy chủ Linux (PA01 mục 4.5, PA02 mục 2.4).

### 5.1. Chuẩn bị `~/.pgpass` và thư mục lưu ngoài volume `pgdata`

- Tạo thư mục lưu sao lưu **nằm ngoài** Docker volume `pgdata` (ví dụ `/var/backups/teamwork-db`) với quyền `0700` thuộc user chạy sao lưu.
- Tạo `~/.pgpass` (quyền `0600`) để `cron` xác thực mà không ghi mật khẩu vào crontab:

  ```text
  # hostname:port:database:username:password
  127.0.0.1:5432:teamwork:teamwork:<mat-khau-cua-moi-truong>
  ```

  ```bash
  chmod 0600 ~/.pgpass
  ```

### 5.2. Mẫu `cron` chạy hằng ngày

Mở `crontab -e` bằng tài khoản vận hành và thêm (không ghi mật khẩu trong file crontab):

```cron
PATH=/usr/lib/postgresql/17/bin:/usr/local/bin:/usr/bin:/bin
# Sao lưu CSDL TeamSync lúc 02:00 UTC mỗi ngày, giữ 7 ngày
0 2 * * * PGHOST=127.0.0.1 PGPORT=5432 PGDATABASE=teamwork PGUSER=teamwork PGSSLMODE=prefer BACKUP_DIR=/var/backups/teamwork-db BACKUP_RETENTION_DAYS=7 /opt/teamwork-backend/scripts/backup-db.sh >> /var/log/teamwork-backup.log 2>&1
```

> Khuyến nghị sao chép định kỳ bản sao lưu từ `/var/backups/teamwork-db` sang một máy chủ/kho lưu trữ riêng ngoài máy chủ CSDL (ví dụ `rsync` qua SSH hoặc kho mã hóa riêng) để tránh mất cả CSDL lẫn bản sao lưu khi hỏng ổ đĩa.

---

## 6. Quy trình khôi phục khi xảy ra sự cố

1. **Xác nhận và kiểm tra tệp sao lưu** (chưa đụng CSDL đích):
   - Chọn đúng tệp `.dump` (và `.dump.sha256` đi kèm nếu có).
   - Có thể kiểm tra trước bằng `sha256sum -c <ten-tep>.dump.sha256` (nếu đang ở cùng thư mục) và `pg_restore --list <ten-tep>.dump | grep flyway_schema_history`.
2. **Dừng service `backend`** để tránh kết nối ghi mới hoặc giữ khóa bảng:
   - **Render:** vào dashboard service `teamsync-backend-test` → **Suspend** (hoặc tạm dừng service).
   - **Docker Compose:** chạy `docker compose --profile backend stop backend`.
3. **Chạy khôi phục trong một giao dịch duy nhất:**

   ```bash
   ./scripts/restore-db.sh --yes /duong/dan/toi/<ten-tep>.dump
   ```

   **Cơ chế an toàn của script:**
   - Kiểm tra tệp tồn tại, khác rỗng, khớp `.sha256` (nếu có) và đọc được bằng `pg_restore --list` **trước khi** kết nối CSDL đích.
   - Kiểm tra **manifest và tính đầy đủ của archive TeamSync** trước khi ghi:
     - Mọi bảng trong `public` (kể cả bảng của migration tương lai) đều phải có đủ cặp `TABLE` và `TABLE DATA` — chặn `--schema-only`, `--data-only` và `--exclude-table-data`.
     - Dữ liệu `public.flyway_schema_history` phải chứa dòng migration nền tảng `V1__create_users_table.sql` thành công (`success = t`) và đủ cặp `TABLE`/`TABLE DATA` cho các bảng tương ứng với từng mốc Flyway đã áp dụng — chặn `--exclude-table` và archive của ứng dụng khác (dù `.sha256` khớp), đồng thời giữ tương thích ngược với các bản sao lưu hợp lệ ở mốc cũ như `V1`.
   - Bắt buộc cờ `--yes` mới thực hiện ghi đè.
   - Lọc bỏ mục TOC cấp schema (`SCHEMA - public`, `COMMENT/ACL - SCHEMA public`) để tránh lỗi `schema "public" already exists`.
   - Chạy toàn bộ trong **1 giao dịch tường minh** (`BEGIN; DROP SCHEMA IF EXISTS public CASCADE; CREATE SCHEMA public; GRANT USAGE ON SCHEMA public TO PUBLIC;` + dữ liệu `pg_restore` + `COMMIT;`) với `psql -v ON_ERROR_STOP=1`:
     - Bảng và dòng `flyway_schema_history` phát sinh sau mốc sao lưu bị dọn sạch nguyên tử. (*Giả định chưa có đối tượng ở schema khác phụ thuộc vào bảng trong `public`; nếu có, `DROP SCHEMA public CASCADE` sẽ gỡ cả đối tượng phụ thuộc đó — xem mục 2.1.*)
     - Khóa ngoại kép vòng `meetings <-> meeting_time_slots` được khôi phục an toàn mà không cần quyền superuser (pha `pre-data` tạo bảng → pha `data` nạp dữ liệu bằng `COPY` → pha `post-data` gắn chỉ mục và `FOREIGN KEY`).
     - Lỗi ở bất kỳ bước nào (kể cả lỗi giải nén/đọc giữa luồng `pg_restore`) sẽ không phát `COMMIT;`, PostgreSQL tự rollback giữ nguyên trạng thái CSDL trước khi chạy.
4. **Khởi động lại `backend`:**
   - **Render:** **Resume** service.
   - **Docker Compose:** `docker compose --profile backend up -d --wait backend`.
5. **Danh mục kiểm tra nghiệm thu sau khôi phục:**
   - [ ] Log khởi động `backend` không có lỗi Flyway (`FlywayException`, lệch checksum) và qua bước Hibernate `ddl-auto=validate`.
   - [ ] `GET /api/health` trả HTTP `200` với nội dung `{"status":"UP"}`.
   - [ ] `flyway_schema_history` khớp đúng mốc phiên bản của tệp sao lưu; không còn bảng phát sinh sau mốc sao lưu.
   - [ ] Đăng nhập được tài khoản mẫu/kiểm thử trước sự cố và đọc lại đúng dữ liệu: nhóm, thành viên, nhiệm vụ, tài nguyên và cuộc họp ở trạng thái `CONFIRMED`.
   - [ ] Rà soát độ lệch với bucket Cloudflare R2 (mục 2.2) và ghi nhận vào nhật ký sự cố.
