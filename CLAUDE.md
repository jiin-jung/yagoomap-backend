# 야구맵 백엔드

Spring Boot 4 / Java 21 / MySQL / Redis. 도메인별 패키지(`domain/*`)와 공통 코드(`global/*`)로 나뉜다.

## 작업 루프

1. 고칠 코드와 호출부를 먼저 읽는다.
2. 동작이 바뀌면 그 동작을 확인하는 테스트를 하나 추가한다.
3. `./gradlew test`가 통과해야 완료다. 실패하거나 못 돌렸으면 그대로 보고한다.

## 규칙

- **인증**: 조회는 기본 공개, 쓰기는 기본 차단. 관리자용 조회 API는 `/api/admin/` 아래에 둔다. 공개 쓰기 API는 `SecurityConfig` 허용 목록과 `SecurityConfigTest`에 함께 추가한다.
- **에러**: `ApiException` + `ErrorCode`를 쓴다.
- **외부 API**: 타임아웃을 설정하고, DB 트랜잭션 안에서 호출하지 않는다.
- **비밀값**: 코드·로그·커밋에 넣지 않는다. 개발은 `.env`, 운영은 `~/.yagoomap/prod.env`.
- **CI**: PR은 CI(`.github/workflows/ci.yml`) 통과 후 `main`에 머지한다.
- **배포**: 운영은 이 컴퓨터의 Docker다. `main`에 머지한 뒤 `./prod.sh up -d --build`로 배포한다.
- **운영 데이터**: `./prod.sh down -v`와 운영 볼륨 삭제는 하지 않는다. 확인용 데이터는 개발 환경에서 만든다.
- **운영 DB**: `ddl-auto: update`라 엔티티 변경이 운영 스키마에 반영된다. 컬럼 이름 변경·삭제는 먼저 확인받는다.
