# 현재 작업

## QP-29 포트폴리오 분석 대상 및 조건 설정

- Jira: [QP-29](https://marcel615.atlassian.net/browse/QP-29) · 상세화·설계 기록: [Confluence](https://marcel615.atlassian.net/wiki/spaces/QP/pages/11141240)
- 브랜치 `feature/QP-29-analysis-conditions`, 기준 `develop` 5274362
- 목표: 선택 종목에 분석 기간·위험 목표·자동/직접 비중 조건을 입력하고 Spring Boot를 거쳐 Python Analytics가 확정한 조건을 화면에 표시한다. 위험 지표 계산과 추천은 제외한다.

### 설계·결정

- `POST /api/analysis/conditions`(Spring Boot) → `POST /portfolio-conditions`(Analytics). 종목 지원 여부는 Spring Boot가, 기간·위험 목표·비중 규칙은 Analytics가 한 곳에서 소유한다. Analytics의 422는 400으로 중계하고 Analytics 장애·불완전 응답은 502다.
- Python 서버는 chunked 본문을 읽지 않으므로 Spring Boot는 Content-Length가 있는 본문을 보낸다(통합 검증에서 발견).
- 계약: `specs/openapi.yaml`, `specs/ui-spec.md`, `specs/analytics-spec.md`에 호환되게 추가했다.

### 검증

- Analytics 68개(신규 16), Spring Boot 13개(신규 6), TypeScript 빌드 통과.
- 격리 Compose(`-p qp29verify`)에서 확정, 필드 오류, Analytics 중단 안내를 브라우저와 API로 확인했다.

### 재개 정보

PR 생성·독립 리뷰·머지 전. 검증 스택 `qp29verify`는 완료 후 정리한다.
