#!/usr/bin/env bash
set -euo pipefail
umask 077

usage() {
    cat <<'EOF'
Cách dùng: scripts/backup-db.sh

Sao lưu schema public của PostgreSQL bằng pg_dump (--format=custom) qua biến môi
trường chuẩn của libpq (PGHOST, PGPORT, PGDATABASE, PGUSER, PGPASSWORD hoặc
~/.pgpass, PGSSLMODE). Không truyền mật khẩu qua đối số dòng lệnh.

Biến môi trường tùy chọn:
  BACKUP_DIR             Thư mục lưu bản sao lưu (mặc định: ./backups)
  BACKUP_RETENTION_DAYS  Số ngày giữ bản sao lưu ở cấp 1 của BACKUP_DIR (mặc định: 7)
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

if [[ $# -eq 1 && ( "$1" == "-h" || "$1" == "--help" ) ]]; then
    usage
    exit 0
elif [[ $# -gt 0 ]]; then
    echo "Lỗi: tham số không hợp lệ: '$*'. Dùng --help để xem hướng dẫn." >&2
    exit 1
fi

retention_days="${BACKUP_RETENTION_DAYS-7}"
if [[ ! "$retention_days" =~ ^[1-9][0-9]*$ ]]; then
    echo "Lỗi: BACKUP_RETENTION_DAYS phải là số nguyên dương (giá trị hiện tại: '${retention_days}'). Không xóa tệp nào." >&2
    exit 1
fi

if [[ -z "${PGDATABASE:-}" ]]; then
    echo "Lỗi: thiếu biến môi trường PGDATABASE. Hãy cấu hình biến libpq (PGHOST, PGPORT, PGDATABASE, PGUSER, PGPASSWORD hoặc ~/.pgpass, PGSSLMODE)." >&2
    exit 1
fi

require_cmd pg_dump
require_cmd pg_restore
check_pg_major_version pg_dump 17
check_pg_major_version pg_restore 17

if command -v sha256sum >/dev/null 2>&1; then
    sha256_cmd=(sha256sum)
elif command -v shasum >/dev/null 2>&1; then
    sha256_cmd=(shasum -a 256)
else
    echo "Lỗi: không tìm thấy 'sha256sum' hoặc 'shasum' để tạo mã kiểm tra SHA-256." >&2
    exit 1
fi

backup_dir="${BACKUP_DIR:-./backups}"
mkdir -p -- "$backup_dir"

safe_db="$(printf '%s' "$PGDATABASE" | tr -c 'A-Za-z0-9._-' '_')"
timestamp="$(date -u +%Y%m%dT%H%M%SZ)"
base_name="${safe_db}_${timestamp}"
final_dump="${backup_dir}/${base_name}.dump"

if [[ -e "$final_dump" || -e "${final_dump}.sha256" ]]; then
    base_name="${base_name}_$$"
    final_dump="${backup_dir}/${base_name}.dump"
    seq=1
    while [[ -e "$final_dump" || -e "${final_dump}.sha256" ]]; do
        final_dump="${backup_dir}/${base_name}_${seq}.dump"
        seq=$((seq + 1))
    done
fi
final_sha="${final_dump}.sha256"
final_dump_name="$(basename -- "$final_dump")"

tmp_dump=""
tmp_sha=""
tmp_toc=""
tmp_history=""
moved_dump=0
finalized=0

cleanup() {
    local exit_code=$?
    if [[ -n "$tmp_dump" ]]; then rm -f -- "$tmp_dump"; fi
    if [[ -n "$tmp_sha" ]]; then rm -f -- "$tmp_sha"; fi
    if [[ -n "$tmp_toc" ]]; then rm -f -- "$tmp_toc"; fi
    if [[ -n "$tmp_history" ]]; then rm -f -- "$tmp_history"; fi
    if [[ "$moved_dump" -eq 1 && "$finalized" -ne 1 ]]; then
        if [[ -n "$final_dump" ]]; then rm -f -- "$final_dump"; fi
        if [[ -n "$final_sha" ]]; then rm -f -- "$final_sha"; fi
    fi
    return "$exit_code"
}
trap cleanup EXIT

tmp_dump="$(mktemp "${backup_dir}/.tmp.backup.XXXXXX")"
tmp_sha="$(mktemp "${backup_dir}/.tmp.sha256.XXXXXX")"
tmp_toc="$(mktemp "${backup_dir}/.tmp.toc.XXXXXX")"
tmp_history="$(mktemp "${backup_dir}/.tmp.history.XXXXXX")"

echo "Bắt đầu sao lưu CSDL '${PGDATABASE}' vào '${final_dump}'..."
pg_dump --format=custom --schema=public --file="$tmp_dump"
chmod 0600 "$tmp_dump"

if [[ ! -s "$tmp_dump" ]]; then
    echo "Lỗi: tệp sao lưu rỗng sau khi chạy pg_dump." >&2
    exit 1
fi

pg_restore --list "$tmp_dump" > "$tmp_toc"
if ! grep -Eq '^[0-9]+;[[:space:]]+[0-9]+[[:space:]]+[0-9]+[[:space:]]+TABLE[[:space:]]+public[[:space:]]+flyway_schema_history([[:space:]]|$)' "$tmp_toc"; then
    echo "Lỗi: tệp sao lưu không chứa bảng public.flyway_schema_history." >&2
    exit 1
fi
if ! grep -Eq '^[0-9]+;[[:space:]]+[0-9]+[[:space:]]+[0-9]+[[:space:]]+TABLE[[:space:]]+DATA[[:space:]]+public[[:space:]]+flyway_schema_history([[:space:]]|$)' "$tmp_toc"; then
    echo "Lỗi: tệp sao lưu không chứa dữ liệu (TABLE DATA) của public.flyway_schema_history." >&2
    exit 1
fi
if ! grep -Eq '^[0-9]+;[[:space:]]+[0-9]+[[:space:]]+[0-9]+[[:space:]]+TABLE[[:space:]]+public[[:space:]]+users([[:space:]]|$)' "$tmp_toc"; then
    echo "Lỗi: tệp sao lưu không chứa bảng public.users." >&2
    exit 1
fi
if ! grep -Eq '^[0-9]+;[[:space:]]+[0-9]+[[:space:]]+[0-9]+[[:space:]]+TABLE[[:space:]]+DATA[[:space:]]+public[[:space:]]+users([[:space:]]|$)' "$tmp_toc"; then
    echo "Lỗi: tệp sao lưu không chứa dữ liệu (TABLE DATA) của public.users." >&2
    exit 1
fi

pg_restore --data-only --schema=public --table=flyway_schema_history -f "$tmp_history" "$tmp_dump"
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
' "$tmp_history"; then
    echo "Lỗi: tệp sao lưu không chứa lịch sử Flyway hợp lệ của TeamSync (thiếu dòng V1__create_users_table.sql thành công)." >&2
    exit 1
fi

hash_value="$("${sha256_cmd[@]}" "$tmp_dump" | awk '{print $1}')"
if [[ ! "$hash_value" =~ ^[0-9a-fA-F]{64}$ ]]; then
    echo "Lỗi: không tính được mã kiểm tra SHA-256 hợp lệ." >&2
    exit 1
fi

printf '%s  %s\n' "$hash_value" "$final_dump_name" > "$tmp_sha"
chmod 0600 "$tmp_sha"

moved_dump=1
mv -f -- "$tmp_dump" "$final_dump"
tmp_dump=""
mv -f -- "$tmp_sha" "$final_sha"
tmp_sha=""
chmod 0600 "$final_dump" "$final_sha"
finalized=1

cutoff_minutes=$((retention_days * 1440))
removed_count=0

while IFS= read -r -d '' old_dump; do
    if [[ "$(basename -- "$old_dump")" == "$final_dump_name" ]]; then
        continue
    fi
    rm -f -- "$old_dump"
    if [[ -e "${old_dump}.sha256" ]]; then
        rm -f -- "${old_dump}.sha256"
    fi
    removed_count=$((removed_count + 1))
done < <(find "$backup_dir" -maxdepth 1 -type f -name '*.dump' -mmin "+${cutoff_minutes}" -print0)

while IFS= read -r -d '' old_sha; do
    matching_dump="${old_sha%.sha256}"
    if [[ ! -e "$matching_dump" ]]; then
        rm -f -- "$old_sha"
    fi
done < <(find "$backup_dir" -maxdepth 1 -type f -name '*.dump.sha256' -mmin "+${cutoff_minutes}" -print0)

echo "Sao lưu thành công: ${final_dump}"
echo "Mã kiểm tra SHA-256: ${final_sha}"
echo "Số bản sao lưu quá hạn (>${retention_days} ngày) đã xóa: ${removed_count}"
