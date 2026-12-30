#!/bin/bash
set -euo pipefail
umask 077
export LC_ALL=C

project=${YAGOOMAP_COMPOSE_PROJECT:-yagoomap-prod}
backup_dir=${YAGOOMAP_BACKUP_DIR:-$HOME/.yagoomap/backups}
container=${YAGOOMAP_MYSQL_CONTAINER:-}
if [[ -z "$container" ]]; then
    container=$(docker ps --quiet --filter "label=com.docker.compose.project=$project" \
        --filter 'label=com.docker.compose.service=mysql')
fi
if [[ -z "$container" || "$container" == *$'\n'* ]]; then
    echo '실행 중인 MySQL 컨테이너 하나를 찾을 수 없습니다.' >&2
    exit 1
fi

mkdir -p -- "$backup_dir"
temp=$(mktemp "$backup_dir/.yagoomap-XXXXXXXX")
trap 'rm -f -- "$temp"' EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

if ! docker exec "$container" sh -ec '
    export MYSQL_PWD="${MYSQL_ROOT_PASSWORD:?}"
    exec mysqldump --user=root --default-character-set=utf8mb4 --single-transaction \
        --no-tablespaces --set-gtid-purged=OFF --routines --events --comments --dump-date \
        --add-drop-database --databases "${MYSQL_DATABASE:?}"
' | gzip > "$temp"; then
    echo 'MySQL 덤프에 실패했습니다.' >&2
    exit 1
fi
if ! gzip -dc < "$temp" | tail -n 1 | grep -q '^-- Dump completed on '; then
    echo 'MySQL 덤프 완료 표시를 찾을 수 없습니다.' >&2
    exit 1
fi

backup="$backup_dir/yagoomap-$(date +%Y%m%d-%H%M%S).sql.gz"
if [[ -e "$backup" || -L "$backup" ]] || ! mv -n -- "$temp" "$backup" || [[ -e "$temp" ]]; then
    echo '백업 파일을 저장할 수 없습니다.' >&2
    exit 1
fi

# 파일 이름의 날짜순으로 정렬된 일반 파일만 보존 개수에 포함한다.
backups=()
for file in "$backup_dir"/yagoomap-*.sql.gz; do
    if [[ -f "$file" && ! -L "$file" && ${file##*/} =~ ^yagoomap-[0-9]{8}-[0-9]{6}\.sql\.gz$ ]]; then
        backups+=("$file")
    fi
done
for ((index=0; index<${#backups[@]}-14; index++)); do
    rm -f -- "${backups[index]}"
done

printf '백업 완료: %s\n' "$backup"
