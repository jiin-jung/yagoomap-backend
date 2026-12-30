#!/bin/bash
# 운영 환경용 docker compose. 예: ./prod.sh up -d --build / ./prod.sh ps / ./prod.sh logs -f app
set -euo pipefail
cd "$(dirname "$0")"
ENV_FILE="${YAGOOMAP_ENV:-$HOME/.yagoomap/prod.env}"

if [ ! -f "$ENV_FILE" ]; then
  # 기존 DB 가 있는데 새 비밀번호를 만들면 접속할 수 없게 된다.
  VOLUMES="$(docker volume ls -q)"
  if grep -qx yagoomap-prod_mysql-data <<< "$VOLUMES"; then
    echo "운영 DB는 있는데 $ENV_FILE 이 없습니다. 원래 파일을 복구하세요." >&2
    exit 1
  fi
  mkdir -p "$(dirname "$ENV_FILE")"
  (umask 077; cat > "$ENV_FILE" <<EOF
# 야구맵 운영 비밀값. 커밋하지 않는다.
# MYSQL 비밀번호는 DB가 만들어진 뒤 여기서만 바꾸면 접속이 끊긴다.
ADMIN_PASSWORD=$(openssl rand -hex 12)
MYSQL_PASSWORD=$(openssl rand -hex 24)
MYSQL_ROOT_PASSWORD=$(openssl rand -hex 24)
GRAFANA_ADMIN_PASSWORD=$(openssl rand -hex 12)
KAKAO_REST_API_KEY=
NAVER_IMAGE_CLIENT_ID=
NAVER_IMAGE_CLIENT_SECRET=
INCHEON_BUS_API_KEY=
EOF
  )
  echo "$ENV_FILE 을 만들었습니다. 외부 API 키는 직접 채워 주세요."
fi

# 기존 prod.env 에 GRAFANA_ADMIN_PASSWORD 가 없으면 한 번만 추가한다.
if ! grep -q '^GRAFANA_ADMIN_PASSWORD=' "$ENV_FILE"; then
  (
    umask 077
    if [ -s "$ENV_FILE" ] && [ "$(tail -c 1 "$ENV_FILE" | wc -l)" -eq 0 ]; then
      printf '\n' >> "$ENV_FILE"
    fi
    printf 'GRAFANA_ADMIN_PASSWORD=%s\n' "$(openssl rand -hex 12)" >> "$ENV_FILE"
  )
  chmod 600 "$ENV_FILE"
  echo "$ENV_FILE 에 GRAFANA_ADMIN_PASSWORD 를 추가했습니다."
fi

# 셸에 같은 이름의 변수가 있으면 env 파일보다 우선하므로 지운다.
unset ADMIN_PASSWORD MYSQL_PASSWORD MYSQL_ROOT_PASSWORD GRAFANA_ADMIN_PASSWORD \
  KAKAO_REST_API_KEY NAVER_IMAGE_CLIENT_ID NAVER_IMAGE_CLIENT_SECRET INCHEON_BUS_API_KEY

exec docker compose --env-file "$ENV_FILE" -f compose.prod.yaml "$@"
