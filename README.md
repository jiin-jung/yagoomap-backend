# ⚾ 야구맵

> 오늘 야구, 어디서 볼까?

야구 중계를 틀어주는 가게를 지도에서 찾고, KBO 경기 일정과 리뷰를 함께 확인하는 서비스의 백엔드입니다.

**서비스 기간**: 2026.05 ~ 2026.08 (현재 운영 종료)

## 주요 기능

- **장소 탐색**: 팀·지역·검색어로 야구 보는 가게 검색
- **경기 일정**: KBO 일정 자동 동기화, 경기 시간대에는 10분마다 스코어 갱신
- **리뷰·제보**: 방문 리뷰와 새 장소 제보, 관리자 검수 후 등록
- **장소 수집**: 카카오 장소 검색 결과를 검수 후보로 저장하고 중복 검사
- **운영**: 실시간 접속자 집계, 사용자 이벤트 통계, 공지

## 기술 스택

Java 21 · Spring Boot 4 · JPA · MySQL · Redis · Prometheus · Docker Compose · Caddy

## 구조

```text
src/main/java/com/study/yagoomap
├── domain
│   ├── place      # 장소, 리뷰, 제보, 수집 후보
│   ├── game       # KBO 경기 일정
│   ├── event      # 사용자 이벤트, 운영 통계
│   ├── presence   # 실시간 접속자
│   ├── notice     # 공지
│   └── incheon    # 버스 도착정보, 날씨
└── global         # 보안, 설정, 에러 처리, 로깅
```

## 로컬 실행

Java 21이 필요합니다. DB를 설정하지 않으면 메모리 DB(H2)로 실행되고, Redis가 없으면 이미지 검색과 접속자 집계가 동작하지 않습니다.

프로젝트 루트에 `.env`를 만듭니다.

```properties
# 관리자 비밀번호 (계정명 admin)
ADMIN_PASSWORD=

# 카카오 장소 검색, 네이버 이미지 검색
kakao.local.base-url=https://dapi.kakao.com
kakao.local.rest-api-key=
naver.image.base-url=https://openapi.naver.com
naver.image.client-id=
naver.image.client-secret=

# 버스·날씨 (선택)
INCHEON_BUS_API_KEY=
```

```bash
./gradlew bootRun   # http://localhost:8081
./gradlew test
```

- API 문서: http://localhost:8081/swagger-ui.html
- 관리자 화면: http://localhost:8081/admin.html
- 제보 사진은 기본 `data/images`에 저장되며 `YAGOOMAP_IMAGES_DIRECTORY`로 위치를 바꿀 수 있습니다.

## 운영 환경

이 컴퓨터의 Docker에서 HTTPS 프록시(Caddy), 앱, MySQL, Redis, Prometheus, Grafana를 함께 실행합니다. 외부에는 열지 않습니다.

```bash
./prod.sh up -d --build   # 배포
./prod.sh ps              # 상태
./prod.sh logs -f app     # 로그
./prod.sh down            # 중지 (데이터는 유지)
```

- 접속: https://localhost , 관리자 화면: https://localhost/admin.html
- 운영 제보 사진은 Docker의 `app-images` 볼륨(`/app/images`)에 저장됩니다.
- 모니터링(Grafana): http://localhost:3001 (계정 `admin`, 비밀번호는 `~/.yagoomap/prod.env`의 `GRAFANA_ADMIN_PASSWORD`)
- 비밀값: 처음 실행할 때 `~/.yagoomap/prod.env`가 만들어집니다. 외부 API 키를 채운 뒤 다시 배포하세요.
- `./prod.sh down -v`는 운영 DB까지 삭제하므로 쓰지 않습니다.
- 브라우저의 인증서 경고를 없애려면 로컬 인증서를 신뢰하도록 등록합니다.

```bash
./prod.sh cp proxy:/data/caddy/pki/authorities/local/root.crt /tmp/yagoomap-ca.crt
sudo security add-trusted-cert -d -r trustRoot -k /Library/Keychains/System.keychain /tmp/yagoomap-ca.crt
```
