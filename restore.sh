#!/bin/bash
set -euo pipefail

apply=0
if [[ ${1:-} == --apply ]]; then
    apply=1
    shift
elif [[ $# -eq 2 && $2 == --apply ]]; then
    apply=1
    set -- "$1"
fi
if [[ $# -ne 1 || ${1:-} == --* ]]; then
    echo '사용법: ./restore.sh [--apply] <백업파일>' >&2
    exit 1
fi

backup=$1
if [[ ! -f "$backup" ]] || ! gzip -dc < "$backup" | tail -n 1 | grep -q '^-- Dump completed on '; then
    echo '완전한 MySQL gzip 백업 파일이 필요합니다.' >&2
    exit 1
fi
# 직전 백업의 보존 정리로 이 파일의 이름이 삭제돼도 열린 파일로 복구한다.
exec 3< "$backup"
project=${YAGOOMAP_COMPOSE_PROJECT:-yagoomap-prod}
verification_container=''
restart_app=0

cleanup() {
    local status=$?
    if [[ -n "$verification_container" ]] && ! docker rm -fv "$verification_container" >/dev/null; then
        status=1
    fi
    if (( restart_app )) && ! docker start "${app_containers[@]}" >/dev/null; then
        echo '앱을 다시 시작하지 못했습니다.' >&2
        status=1
    fi
    exit "$status"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

if (( apply )); then
    confirmation="RESTORE $project"
    if [[ ! -t 0 ]] || ! IFS= read -r -p "DB를 덮어쓰려면 '$confirmation'을 입력하세요: " answer \
        || [[ "$answer" != "$confirmation" ]]; then
        echo '확인 문구가 일치하지 않아 복구를 중단했습니다.' >&2
        exit 1
    fi

    container=${YAGOOMAP_MYSQL_CONTAINER:-}
    if [[ -z "$container" ]]; then
        container=$(docker ps --quiet --filter "label=com.docker.compose.project=$project" \
            --filter 'label=com.docker.compose.service=mysql')
    fi
    if [[ -z "$container" || "$container" == *$'\n'* ]]; then
        echo '실행 중인 MySQL 컨테이너 하나를 찾을 수 없습니다.' >&2
        exit 1
    fi

    app_ids=$(docker ps --quiet --filter "label=com.docker.compose.project=$project" \
        --filter 'label=com.docker.compose.service=app')
    if [[ -n "$app_ids" ]]; then
        IFS=' ' read -r -a app_containers <<< "${app_ids//$'\n'/ }"
        restart_app=1
        docker stop "${app_containers[@]}" >/dev/null
    fi

    YAGOOMAP_MYSQL_CONTAINER="$container" "$(dirname "$0")/backup.sh"
    # 가져오기에 실패하면 일부만 복구됐을 수 있으므로 앱은 중지 상태로 둔다.
    restart_app=0
    if ! gzip -dc <&3 | docker exec -i "$container" sh -ec '
        export MYSQL_PWD="${MYSQL_ROOT_PASSWORD:?}"
        exec mysql --user=root --default-character-set=utf8mb4 --binary-mode
    '; then
        echo 'DB 복구에 실패했습니다. 직전 백업으로 복구를 다시 시도하세요.' >&2
        exit 1
    fi
    if [[ -n "$app_ids" ]]; then
        docker start "${app_containers[@]}" >/dev/null
    fi
    echo 'DB 복구 완료'
    exit 0
fi

verification_container=$(docker create --network none --label "io.yagoomap.restore.project=$project" \
    --env MYSQL_ALLOW_EMPTY_PASSWORD=yes mysql:8.4)
docker start "$verification_container" >/dev/null
for ((attempt=0; attempt<90; attempt++)); do
    if docker exec "$verification_container" mysql --user=root --host=127.0.0.1 \
        --execute='SELECT 1' >/dev/null 2>&1; then
        break
    fi
    sleep 1
done
if (( attempt == 90 )); then
    echo '복구 확인용 MySQL이 시작되지 않았습니다.' >&2
    exit 1
fi

gzip -dc <&3 | docker exec -i "$verification_container" \
    mysql --user=root --default-character-set=utf8mb4 --binary-mode

count_queries="
    SELECT CONCAT('SELECT ', QUOTE(TABLE_SCHEMA), ', ', QUOTE(TABLE_NAME),
        ', COUNT(*) FROM \`', REPLACE(TABLE_SCHEMA, '\`', '\`\`'),
        '\`.\`', REPLACE(TABLE_NAME, '\`', '\`\`'), '\`;')
    FROM information_schema.TABLES
    WHERE TABLE_TYPE = 'BASE TABLE'
        AND TABLE_SCHEMA NOT IN ('mysql', 'sys', 'information_schema', 'performance_schema')
    ORDER BY TABLE_SCHEMA, TABLE_NAME"
printf '데이터베이스\t테이블\t행 수\n'
docker exec "$verification_container" mysql --user=root --default-character-set=utf8mb4 \
    --batch --skip-column-names --raw --execute="$count_queries" | \
    docker exec -i "$verification_container" mysql --user=root --default-character-set=utf8mb4 \
        --binary-mode --batch --skip-column-names
