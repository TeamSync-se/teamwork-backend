#!/usr/bin/env bash
set -euo pipefail

usage() {
    cat <<'EOF'
Cách dùng: scripts/restore-db.sh --yes <tệp.dump>

Khôi phục schema public của PostgreSQL từ tệp sao lưu custom format trong một
giao dịch duy nhất, qua biến môi trường chuẩn của libpq (PGHOST, PGPORT,
PGDATABASE, PGUSER, PGPASSWORD hoặc ~/.pgpass, PGSSLMODE). Không truyền mật khẩu
qua đối số dòng lệnh.

Tùy chọn:
  --yes        Xác nhận ghi đè toàn bộ schema public của CSDL đích (bắt buộc)
  -h, --help   Hiển thị hướng dẫn sử dụng
EOF
}

require_cmd() {
    local cmd="$1"
    if ! command -v "$cmd" >/dev/null 2>&1; then
        echo "Lỗi: không tìm thấy lệnh bắt buộc '${cmd}'." >&2
        exit 1
    fi
}

check_pg_major_version() {
    local cmd="$1"
    local min_major="$2"
    local version_line major
    version_line="$("$cmd" --version 2>/dev/null | head -n 1 || true)"
    major="$(printf '%s\n' "$version_line" | sed -nE 's/.*\) ([0-9]+).*/\1/p')"
    if [[ ! "$major" =~ ^[0-9]+$ ]]; then
        echo "Lỗi: không xác định được phiên bản '${cmd}' (${version_line})." >&2
        exit 1
    fi
    if (( major < min_major )); then
        echo "Lỗi: yêu cầu '${cmd}' phiên bản >= ${min_major}, hiện tại là ${major}." >&2
        exit 1
    fi
}

confirmed=0
backup_file=""

while [[ $# -gt 0 ]]; do
    case "$1" in
        --yes)
            confirmed=1
            shift
            ;;
        -h|--help)
            usage
            exit 0
            ;;
        --)
            shift
            if [[ $# -ne 1 ]]; then
                echo "Lỗi: cần truyền đúng một đường dẫn tệp sao lưu." >&2
                exit 1
            fi
            if [[ -n "$backup_file" ]]; then
                echo "Lỗi: chỉ được truyền một đường dẫn tệp sao lưu." >&2
                exit 1
            fi
            backup_file="$1"
            shift
            ;;
        -*)
            echo "Lỗi: tùy chọn không hợp lệ: '$1'. Dùng --help để xem hướng dẫn." >&2
            exit 1
            ;;
        *)
            if [[ -n "$backup_file" ]]; then
                echo "Lỗi: chỉ được truyền một đường dẫn tệp sao lưu." >&2
                exit 1
            fi
            backup_file="$1"
            shift
            ;;
    esac
done

if [[ "$confirmed" -ne 1 ]]; then
    echo "Lỗi: cần truyền cờ --yes để xác nhận ghi đè toàn bộ schema public của CSDL đích." >&2
    exit 1
fi

if [[ -z "$backup_file" ]]; then
    echo "Lỗi: thiếu đường dẫn tệp sao lưu. Dùng --help để xem hướng dẫn." >&2
    exit 1
fi

if [[ -z "${PGDATABASE:-}" ]]; then
    echo "Lỗi: thiếu biến môi trường PGDATABASE. Hãy cấu hình biến libpq (PGHOST, PGPORT, PGDATABASE, PGUSER, PGPASSWORD hoặc ~/.pgpass, PGSSLMODE)." >&2
    exit 1
fi

require_cmd pg_restore
require_cmd psql
check_pg_major_version pg_restore 17
check_pg_major_version psql 17

if [[ ! -f "$backup_file" || ! -r "$backup_file" ]]; then
    echo "Lỗi: tệp sao lưu không tồn tại hoặc không đọc được: '${backup_file}'." >&2
    exit 1
fi

if [[ ! -s "$backup_file" ]]; then
    echo "Lỗi: tệp sao lưu rỗng: '${backup_file}'." >&2
    exit 1
fi

sha_file="${backup_file}.sha256"
if [[ -e "$sha_file" ]]; then
    if [[ ! -f "$sha_file" || ! -r "$sha_file" ]]; then
        echo "Lỗi: không đọc được tệp mã kiểm tra '${sha_file}'." >&2
        exit 1
    fi
    if command -v sha256sum >/dev/null 2>&1; then
        sha256_cmd=(sha256sum)
    elif command -v shasum >/dev/null 2>&1; then
        sha256_cmd=(shasum -a 256)
    else
        echo "Lỗi: tìm thấy '${sha_file}' nhưng không có 'sha256sum' hoặc 'shasum' để kiểm tra." >&2
        exit 1
    fi

    expected_hash="$(awk 'NF {print $1; exit}' "$sha_file")"
    if [[ ! "$expected_hash" =~ ^[0-9a-fA-F]{64}$ ]]; then
        echo "Lỗi: định dạng tệp mã kiểm tra '${sha_file}' không hợp lệ." >&2
        exit 1
    fi

    actual_hash="$("${sha256_cmd[@]}" "$backup_file" | awk '{print $1}')"
    if [[ ! "$actual_hash" =~ ^[0-9a-fA-F]{64}$ ]]; then
        echo "Lỗi: không tính được mã SHA-256 cho '${backup_file}'." >&2
        exit 1
    fi

    expected_lower="$(printf '%s' "$expected_hash" | tr 'A-F' 'a-f')"
    actual_lower="$(printf '%s' "$actual_hash" | tr 'A-F' 'a-f')"
    if [[ "$expected_lower" != "$actual_lower" ]]; then
        echo "Lỗi: mã kiểm tra SHA-256 của '${backup_file}' không khớp với '${sha_file}'. Hủy khôi phục, CSDL đích không bị thay đổi." >&2
        exit 1
    fi
else
    echo "Cảnh báo: không tìm thấy tệp '${sha_file}' đi kèm; bỏ qua bước đối chiếu SHA-256." >&2
fi

tmp_dir="$(mktemp -d)"
cleanup() {
    local exit_code=$?
    if [[ -n "${tmp_dir:-}" ]]; then rm -rf -- "$tmp_dir"; fi
    return "$exit_code"
}
trap cleanup EXIT

validate_teamsync_archive() {
    local toc_path="$1"
    local archive_path="$2"
    local history_sql="$3"

    if ! grep -Eq '^[0-9]+;[[:space:]]+[0-9]+[[:space:]]+[0-9]+[[:space:]]+TABLE[[:space:]]+public[[:space:]]+flyway_schema_history([[:space:]]|$)' "$toc_path"; then
        echo "Lỗi: archive không chứa bảng public.flyway_schema_history. Hủy khôi phục, CSDL đích không bị thay đổi." >&2
        exit 1
    fi
    if ! grep -Eq '^[0-9]+;[[:space:]]+[0-9]+[[:space:]]+[0-9]+[[:space:]]+TABLE[[:space:]]+DATA[[:space:]]+public[[:space:]]+flyway_schema_history([[:space:]]|$)' "$toc_path"; then
        echo "Lỗi: archive không chứa dữ liệu (TABLE DATA) của public.flyway_schema_history. Hủy khôi phục, CSDL đích không bị thay đổi." >&2
        exit 1
    fi
    if ! grep -Eq '^[0-9]+;[[:space:]]+[0-9]+[[:space:]]+[0-9]+[[:space:]]+TABLE[[:space:]]+public[[:space:]]+users([[:space:]]|$)' "$toc_path"; then
        echo "Lỗi: archive không chứa bảng public.users. Hủy khôi phục, CSDL đích không bị thay đổi." >&2
        exit 1
    fi
    if ! grep -Eq '^[0-9]+;[[:space:]]+[0-9]+[[:space:]]+[0-9]+[[:space:]]+TABLE[[:space:]]+DATA[[:space:]]+public[[:space:]]+users([[:space:]]|$)' "$toc_path"; then
        echo "Lỗi: archive không chứa dữ liệu (TABLE DATA) của public.users. Hủy khôi phục, CSDL đích không bị thay đổi." >&2
        exit 1
    fi

    if ! pg_restore --data-only --schema=public --table=flyway_schema_history -f "$history_sql" "$archive_path"; then
        echo "Lỗi: không trích xuất được dữ liệu public.flyway_schema_history từ archive. Hủy khôi phục, CSDL đích không bị thay đổi." >&2
        exit 1
    fi

    if ! awk -F'\t' '
        /^COPY public\.flyway_schema_history \(/ {
            in_copy = 1
            script_idx = 0
            success_idx = 0
            header = $0
            sub(/^COPY public\.flyway_schema_history \(/, "", header)
            sub(/\) FROM stdin;[[:space:]]*$/, "", header)
            n = split(header, cols, /,[[:space:]]*/)
            for (i = 1; i <= n; i++) {
                gsub(/^"|"$/, "", cols[i])
                if (cols[i] == "script") script_idx = i
                if (cols[i] == "success") success_idx = i
            }
            next
        }
        in_copy && $0 == "\\." {
            in_copy = 0
            next
        }
        in_copy && script_idx > 0 && success_idx > 0 {
            if ($script_idx == "V1__create_users_table.sql" && $success_idx == "t") {
                found = 1
            }
        }
        END {
            exit (found ? 0 : 1)
        }
    ' "$history_sql"; then
        echo "Lỗi: archive không chứa lịch sử Flyway hợp lệ của TeamSync (thiếu dòng V1__create_users_table.sql thành công trong public.flyway_schema_history). Hủy khôi phục, CSDL đích không bị thay đổi." >&2
        exit 1
    fi
}

toc_file="${tmp_dir}/toc.list"
filtered_toc="${tmp_dir}/toc.filtered.list"
history_file="${tmp_dir}/flyway_history.sql"

if ! pg_restore --list "$backup_file" > "$toc_file"; then
    echo "Lỗi: tệp sao lưu '${backup_file}' bị hỏng hoặc không phải định dạng custom hợp lệ. Hủy khôi phục, CSDL đích không bị thay đổi." >&2
    exit 1
fi

if ! grep -Eq '^[0-9]+;' "$toc_file"; then
    echo "Lỗi: tệp sao lưu '${backup_file}' không có mục dữ liệu nào trong mục lục. Hủy khôi phục, CSDL đích không bị thay đổi." >&2
    exit 1
fi

# Loại bỏ mục cấp schema public (SCHEMA / COMMENT / ACL) để tránh lỗi
# "schema public already exists" khi chạy trong cùng giao dịch với CREATE SCHEMA public.
sed -E 's/^([0-9]+;[[:space:]]+[0-9]+[[:space:]]+[0-9]+[[:space:]]+(SCHEMA[[:space:]]+-[[:space:]]+public|(COMMENT|ACL)[[:space:]]+-[[:space:]]+SCHEMA[[:space:]]+public)([[:space:]]|$))/;\1/' \
    "$toc_file" > "$filtered_toc"

validate_teamsync_archive "$filtered_toc" "$backup_file" "$history_file"

echo "Bắt đầu khôi phục '${backup_file}' vào CSDL '${PGDATABASE}' (1 giao dịch)..."

{
    cat <<'SQL'
BEGIN;
SET client_min_messages = warning;
DROP SCHEMA IF EXISTS public CASCADE;
CREATE SCHEMA public;
GRANT USAGE ON SCHEMA public TO PUBLIC;
SQL
    pg_restore --no-owner --no-privileges --schema=public --use-list="$filtered_toc" -f - "$backup_file" || exit $?
    printf '\nCOMMIT;\n'
} | psql -v ON_ERROR_STOP=1 --no-psqlrc --quiet -o /dev/null

echo "Khôi phục CSDL '${PGDATABASE}' thành công từ '${backup_file}'."
