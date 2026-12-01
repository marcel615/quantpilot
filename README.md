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

기본 개발 브랜치는 `develop`, 안정 버전 브랜치는 `main`입니다. [Hansam 프로젝트 설정](hansam.yaml)은 [Jira QP 보드](https://marcel615.atlassian.net/jira/software/projects/QP/boards/35)와 연결합니다. 날짜별 개발 기록은 [Confluence 프로젝트 논의](https://marcel615.atlassian.net/wiki/spaces/QP/pages/6488065)에서 확인합니다.

기능의 완료 조건에 필요한 명세·Analytics 변경을 같은 Jira Task와 PR에서 처리합니다. 공식 명세는 승인 후 같은 PR에 반영합니다. Task·Epic별 설계 결정과 계약 변경 협의는 [기획 및 설계](https://marcel615.atlassian.net/wiki/spaces/QP/pages/4161542), 운영 흐름은 [프로젝트 안내](https://marcel615.atlassian.net/wiki/spaces/QP/pages/3866634)에서 확인합니다.
