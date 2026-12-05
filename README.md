# QuantPilot

가격 데이터 수집과 예측·방어 자산 연구를 위한 프로젝트입니다.

| 경로 | 내용 |
|---|---|
| [specs/](specs/) | [요구사항](specs/requirements.md), [분석 명세](specs/analytics-spec.md), [OpenAPI](specs/openapi.yaml), [인증](specs/auth-policy.md), [데이터 모델](specs/schema.dbml), [UI](specs/ui-spec.md) |
| [analytics/](analytics/) | 데이터 수집, 예측, 방어 ETF 분석, 재현 명령과 테스트 |
| [backend/](backend/) | Spring Boot 개발 API |
| [frontend/](frontend/) | React 화면과 탐색 구조 |
| [docs/](docs/) | [현재 작업](docs/current-task.md) |

Python 3.12에서 `analytics/`로 이동해 `python -m pip install -r requirements.txt`와 `python -m unittest discover -s tests -v`를 실행합니다. 데이터 제공자 연결과 로컬 산출물 경로는 [Analytics 안내](analytics/README.md)를 참고합니다.

## 서비스 초기 환경 실행

Python 3.12, JDK 17, Node.js 22.12 이상이 필요합니다. 첫 백엔드 실행 시 Gradle Wrapper가 Gradle 배포본과 빌드 의존성을 내려받습니다. 저장소 루트에서 각 구성 요소를 별도 터미널에서 실행합니다.

| 구성 요소 | 설치 및 실행 | 주소 |
|---|---|---|
| Python 예제 분석 | `cd analytics`, `python -m analysis_demo` | `127.0.0.1:8001` |
| Spring Boot | `cd backend`, Windows PowerShell에서 `.\gradlew.bat bootRun`, macOS·Linux에서 `./gradlew bootRun` | `127.0.0.1:8080` |
| React | `cd frontend`, `npm ci`, `npm run dev` | `127.0.0.1:5173` |

Vite가 표시한 로컬 주소에서 대시보드를 엽니다. 기존 합성 분석은 **포트폴리오 분석 → 합성 분석 예제**(`#/analysis/demo`)에서 **예제 분석 실행**을 선택합니다. 합성 가격의 누적 수익률 10%와 최대 낙폭 25%가 표시됩니다. Python 프로세스를 중지한 뒤 다시 실행하면 분석 실패 안내가 표시됩니다. 서비스는 로컬 개발용이며 예제에 시세 공급자 자격 증명이 필요하지 않습니다.

백엔드 빌드와 테스트는 `backend/`에서 Windows PowerShell의 `.\gradlew.bat clean build` 또는 macOS·Linux의 `./gradlew clean build`로 실행합니다. 테스트만 실행하려면 Wrapper에 `test`를 전달합니다. 프론트엔드 타입 검사는 `frontend/`에서 `npm run typecheck`로 실행합니다. `npm run build`는 타입 검사와 Vite 프로덕션 빌드를 순서대로 실행합니다.

### PostgreSQL 개발 환경

Docker Compose와 실행 중인 Docker 엔진이 필요합니다. 저장소 루트에서 로컬 DB 암호를 환경 변수에 설정합니다.

- PowerShell 7에서 `$env:SPRING_DATASOURCE_PASSWORD = Read-Host '로컬 DB 암호' -MaskInput`
- Bash에서 `read -rsp '로컬 DB 암호: ' SPRING_DATASOURCE_PASSWORD; export SPRING_DATASOURCE_PASSWORD`

같은 터미널에서 `docker compose up -d --wait postgres`로 PostgreSQL 17을 시작합니다. 이어 Spring Boot에 연결 정보를 설정합니다.

| 환경 변수 | 로컬 개발 값 |
|---|---|
| `SPRING_DATASOURCE_URL` | `jdbc:postgresql://127.0.0.1:5432/quantpilot` |
| `SPRING_DATASOURCE_USERNAME` | `quantpilot` |
| `SPRING_DATASOURCE_PASSWORD` | Compose 시작 시 설정한 암호 |

`backend/`에서 PowerShell은 `.\gradlew.bat bootRun --args="--spring.profiles.active=postgres"`, macOS·Linux는 `./gradlew bootRun --args="--spring.profiles.active=postgres"`를 실행합니다. 포트가 사용 중이면 Compose를 시작하기 전에 `QUANTPILOT_DB_PORT`를 지정하고 JDBC URL의 포트도 맞춥니다. 볼륨을 처음 만들 때의 암호가 DB에 유지됩니다. `docker compose down`으로 컨테이너를 내리면 로컬 데이터는 볼륨에 남습니다.

Flyway는 `backend/src/main/resources/db/migration/`의 SQL을 적용합니다. 새 테이블은 `quantpilot` 스키마에 추가하고, 적용된 파일에 변경이 필요하면 새 버전의 마이그레이션을 만듭니다. Hibernate는 매핑을 검증합니다. 기본 합성 분석 실행은 위 실행 표대로 사용할 수 있습니다. 백엔드 전체 테스트는 Docker 엔진에서 테스트 전용 PostgreSQL을 시작하므로 별도 Compose 인스턴스가 필요하지 않습니다.

기본 개발 브랜치는 `develop`, 안정 버전 브랜치는 `main`입니다. [Hansam 프로젝트 설정](hansam.yaml)은 [Jira QP 보드](https://marcel615.atlassian.net/jira/software/projects/QP/boards/35)와 연결합니다. 날짜별 개발 기록은 [Confluence 프로젝트 논의](https://marcel615.atlassian.net/wiki/spaces/QP/pages/6488065)에서 확인합니다.

기능의 완료 조건에 필요한 명세·Analytics 변경을 같은 Jira Task와 PR에서 처리합니다. 공식 명세는 승인 후 같은 PR에 반영합니다. Task·Epic별 설계 결정과 계약 변경 협의는 [기획 및 설계](https://marcel615.atlassian.net/wiki/spaces/QP/pages/4161542), 운영 흐름은 [프로젝트 안내](https://marcel615.atlassian.net/wiki/spaces/QP/pages/3866634)에서 확인합니다.
