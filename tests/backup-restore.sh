#!/bin/bash
# 실제 MySQL을 사용하는 통합 테스트. macOS에서 저장소 루트의 스크립트로 실행한다.
set -euo pipefail
umask 077

cd "$(dirname "$0")/.."
export YAGOOMAP_COMPOSE_PROJECT=yagoomap-backup-test
unset YAGOOMAP_MYSQL_CONTAINER
project=$YAGOOMAP_COMPOSE_PROJECT
if [[ -n $(docker ps -aq --filter "label=com.docker.compose.project=$project") ]]; then
    echo "기존 $project 컨테이너가 있습니다." >&2
    exit 1
fi

temp=$(mktemp -d "$PWD/.backup-test.XXXXXXXX")
compose=(docker compose -p "$project" -f "$temp/compose.yaml")
export YAGOOMAP_BACKUP_DIR="$temp/backups"
export YAGOOMAP_TEST_PASSWORD
YAGOOMAP_TEST_PASSWORD=$(openssl rand -hex 24)

cleanup() {
    local status=$?
    "${compose[@]}" down -v || status=1
    rm -rf -- "$temp"
    exit "$status"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

printf '%s\n' 'services:
  mysql:
    image: mysql:8.4
    network_mode: none
    environment:
      MYSQL_ROOT_PASSWORD: ${YAGOOMAP_TEST_PASSWORD:?}
      MYSQL_DATABASE: yagoomap
  app:
    image: mysql:8.4
    network_mode: none
    init: true
    entrypoint: [sleep, "3600"]' > "$temp/compose.yaml"
"${compose[@]}" up -d
mysql=$("${compose[@]}" ps -q mysql)
app=$("${compose[@]}" ps -q app)

query() {
    docker exec "$mysql" sh -ec '
        export MYSQL_PWD="$MYSQL_ROOT_PASSWORD"
        exec mysql --user=root --host=127.0.0.1 --default-character-set=utf8mb4 \
            --batch --skip-column-names --execute="$1"
    ' sh "$1"
}

apply_restore() {
    python3 -c '
import os, pty, subprocess, sys

master, terminal = pty.openpty()
child = subprocess.Popen(sys.argv[2:], stdin=terminal)
os.close(terminal)
try:
    os.write(master, (sys.argv[1] + "\n").encode())
    sys.exit(child.wait(timeout=60))
except subprocess.TimeoutExpired:
    child.terminate()
    raise
finally:
    os.close(master)
' "$1" ./restore.sh --apply "$backup"
}

for ((attempt=0; attempt<90; attempt++)); do
    if query 'SELECT 1' >/dev/null 2>&1; then break; fi
    sleep 1
done
query "CREATE TABLE yagoomap.places (id INT PRIMARY KEY, name VARCHAR(40));
    INSERT INTO yagoomap.places VALUES (1, '잠실 야구장 ⚾'), (2, '인천 응원 🦄');"
select_places='SELECT id, name FROM yagoomap.places ORDER BY id'
original=$(query "$select_places")
[[ "$original" == $'1\t잠실 야구장 ⚾\n2\t인천 응원 🦄' ]]
YAGOOMAP_MYSQL_CONTAINER="$mysql" ./backup.sh
backups=("$YAGOOMAP_BACKUP_DIR"/yagoomap-*.sql.gz)
[[ ${#backups[@]} -eq 1 && $(stat -f %Lp "${backups[0]}") == 600 ]]
backup="$YAGOOMAP_BACKUP_DIR/yagoomap-19990101-000000.sql.gz"
mv "${backups[0]}" "$backup"

query 'DELETE FROM yagoomap.places'
report=$(./restore.sh "$backup")
[[ "$report" == *$'yagoomap\tplaces\t2'* && -z $(query "$select_places") ]]
[[ -z $(docker ps -aq --filter "label=io.yagoomap.restore.project=$project") ]]
printf '복구 확인 행 수와 임시 컨테이너 정리 확인\n'

for ((index=0; index<14; index++)); do
    printf -v retained '%s/yagoomap-20000101-0000%02d.sql.gz' "$YAGOOMAP_BACKUP_DIR" "$index"
    touch "$retained"
done
unrelated="$YAGOOMAP_BACKUP_DIR/yagoomap-20000101-00000.sql.gz"
touch "$unrelated"
size=$(stat -f %z "$backup")
dd if="$backup" of="$temp/damaged.sql.gz" bs=1 count=$((size-8)) 2>/dev/null
if ./restore.sh --apply "$temp/damaged.sql.gz" 2> "$temp/error"; then exit 1; fi
grep -q '완전한 MySQL gzip 백업 파일이 필요합니다' "$temp/error"
if apply_restore WRONG > "$temp/error" 2>&1; then exit 1; fi
grep -q '확인 문구가 일치하지 않아' "$temp/error"
[[ -z $(query "$select_places") ]]
printf '손상된 gzip 및 확인 문구 불일치 거부 확인\n'

query 'DROP DATABASE yagoomap'
if apply_restore "RESTORE $project" > "$temp/error" 2>&1; then exit 1; fi
grep -q 'MySQL 덤프에 실패했습니다' "$temp/error"
[[ $(docker inspect --format '{{.State.Running}}' "$app") == true ]]
backups=("$YAGOOMAP_BACKUP_DIR"/yagoomap-????????-??????.sql.gz)
shopt -s nullglob
incomplete=("$YAGOOMAP_BACKUP_DIR"/.yagoomap-*)
[[ ${#backups[@]} -eq 15 && ${#incomplete[@]} -eq 0 && -f "$backup" ]]
printf '사전 백업 실패 시 복구 중단, 앱 재시작 및 백업 보존 확인\n'

query 'CREATE DATABASE yagoomap; CREATE TABLE yagoomap.stale (id INT);'
started_at=$(docker inspect --format '{{.State.StartedAt}}' "$app")
apply_restore "RESTORE $project"
[[ $(query "$select_places") == "$original" ]]
[[ $(query 'SHOW TABLES FROM yagoomap') == places ]]
[[ $(docker inspect --format '{{.State.Running}}' "$app") == true ]]
[[ $(docker inspect --format '{{.State.StartedAt}}' "$app") != "$started_at" ]]
backups=("$YAGOOMAP_BACKUP_DIR"/yagoomap-????????-??????.sql.gz)
[[ ${#backups[@]} -eq 14 && ! -e "$backup" && -f "$unrelated" ]]
printf '한글·이모지 데이터 일치, 앱 재시작 및 최근 백업 14개 보존 확인\n'
