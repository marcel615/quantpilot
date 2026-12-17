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

### Docker Compose로 전체 실행

Docker Compose와 실행 중인 Docker 엔진이 필요합니다. 저장소 루트에 `.env`가 없으면 [예시 파일](.env.example)을 복사하고, 아래 PostgreSQL 개발 환경의 암호 설정을 따릅니다.

```sh
docker compose up -d --build --wait
```

브라우저에서 `http://127.0.0.1:5173`을 열고 **포트폴리오 분석 → 합성 분석 예제**에서 **예제 분석 실행**을 선택합니다. React가 같은 주소의 API를 호출하면 Spring Boot가 Python Analytics로 요청을 전달합니다. PostgreSQL 연결과 Flyway 적용을 마친 Spring Boot가 분석 요청에 응답하면 React 서비스가 기동합니다.

Vite 등 다른 프로세스가 5173 포트를 사용 중이면 루트 `.env`에 `QUANTPILOT_WEB_PORT`를 지정하고 해당 포트로 접속합니다. PostgreSQL에는 기존 `QUANTPILOT_DB_PORT` 설정이 적용됩니다. 상태는 `docker compose ps`, 서비스별 로그는 `docker compose logs backend`처럼 확인합니다.

```sh
docker compose down
```

이 명령은 컨테이너와 네트워크를 종료하고 PostgreSQL 볼륨을 보존합니다. 같은 저장소 디렉터리에서 재실행하면 기존 DB를 사용합니다.

### 호스트에서 구성 요소별 실행

Python 3.12, JDK 17, Node.js 20.19 이상인 20.x, 22.13 이상인 22.x 또는 24 이상이 필요합니다. 첫 백엔드 실행 시 Gradle Wrapper가 Gradle 배포본과 빌드 의존성을 내려받습니다. 저장소 루트에서 각 구성 요소를 별도 터미널에서 실행합니다.

| 구성 요소 | 설치 및 실행 | 주소 |
|---|---|---|
| Python 예제 분석 | `cd analytics`, `python -m analysis_demo` | `127.0.0.1:8001` |
| Spring Boot | 기본 예제는 `cd backend` 후 Windows에서 `.\gradlew.bat bootRun`, macOS·Linux에서 `./gradlew bootRun`. DB를 연결하려면 아래 PostgreSQL 절차 사용 | `127.0.0.1:8080` |
| React | `cd frontend`, `npm ci`, `npm run dev` | `127.0.0.1:5173` |

Vite가 표시한 로컬 주소에서 대시보드를 엽니다. 기존 합성 분석은 **포트폴리오 분석 → 합성 분석 예제**(`#/analysis/demo`)에서 **예제 분석 실행**을 선택합니다. 합성 가격의 누적 수익률 10%와 최대 낙폭 25%가 표시됩니다. Python 프로세스를 중지한 뒤 다시 실행하면 분석 실패 안내가 표시됩니다. 서비스는 로컬 개발용이며 예제에 시세 공급자 자격 증명이 필요하지 않습니다.

분석 조건은 `#/analysis?symbol=NVDA&symbol=SPY`처럼 종목을 선택한 뒤 **분석 조건** 영역에서 기간·줄이고 싶은 위험·비중을 입력하고 **분석 조건 확인**을 선택합니다. React의 요청은 Spring Boot의 `POST /api/analysis/conditions`를 거쳐 Python Analytics의 `POST /portfolio-conditions`로 전달되며, 확정된 조건 또는 필드별 오류가 표시됩니다. 종목 목록은 외부 공급원에서 불러오므로 인터넷 연결이 필요합니다. 규칙은 [OpenAPI](specs/openapi.yaml)와 [분석 명세](specs/analytics-spec.md#포트폴리오-분석-조건)를 따릅니다.

조건을 확정하면 아래에 **위험 분석 실행**이 나타납니다. 선택하면 React가 Spring Boot의 `POST /api/analysis/risk`를 호출하고, Spring Boot가 종목 업종을 더해 Python Analytics의 `POST /portfolio-risk`로 전달합니다. Analytics가 Alpaca IEX의 분할조정 일봉으로 누적 수익률, 변동성, 최대 낙폭, 급락일, 동반 하락, 종목 간 상관관계와 업종 집중도를 계산해 보여줍니다. 시세를 읽으므로 **루트 `.env`의 `APCA_API_KEY_ID`·`APCA_API_SECRET_KEY`가 필요**하며 Docker Compose도 이 값을 Analytics 컨테이너에 전달합니다. 자격 증명이 없거나 공급원에 접속할 수 없으면 시세 공급원 장애 안내가 표시됩니다. 계산에 필요한 가격이 없는 종목·기간은 결과 대신 부족한 내용을 안내합니다. 규칙은 [분석 명세](specs/analytics-spec.md#포트폴리오-위험-분석)를 따르며, Analytics 단독으로는 `cd analytics`, `python -m portfolio_risk --symbols NVDA SPY --weights 60 40 --start 2025-12-01 --end 2026-11-30`으로 같은 계산을 JSON으로 확인할 수 있습니다.

조건을 확정하고 **투자 성향별 비교** 화면(`#/analysis/compare`)에서 **추천 조합 계산**을 선택합니다. 위험 분석과 같은 자격 증명이 필요합니다. 예를 들어 SPY 한 종목, 2025년 전체, 자동 비중·최소 0%로 수익 추구형·균형형·안정 추구형을 함께 비교합니다. 유형을 선택하면 ETF 자체 장기 성과와 선정·검증 기간의 편입 전후 차이를 볼 수 있습니다. [평가 규칙](specs/analytics-spec.md#투자-성향별-포트폴리오-추천)과 [재현 방법](analytics/README.md#투자-성향별-추천-검증)을 참고하세요.

로그인하면 개인 투자 자산을 관리할 수 있습니다(`postgres` 프로필의 Docker Compose 실행 기준). 종목 목록·상세의 **관심 종목 등록**과 `#/watchlist`, 투자 성향별 비교의 **이 조합을 투자 계획으로 저장**과 `#/portfolios`의 계획·실제 투자 저장·수정·삭제 및 계획의 실제 투자 전환, `#/portfolios/management`의 실제 투자 개별·통합 성과(최근 마감 거래일 종가 기준 평가금액·미실현 손익·수익률·종목·업종 비중·집중도)와 **계좌 전체 편입 전후 비교**를 사용합니다. 성과와 비교는 시세를 읽으므로 위험 분석과 같은 Alpaca 자격 증명이 필요하며, 투자 계획은 실제 자산 성과에 합산하지 않습니다. 규칙은 [요구사항](specs/requirements.md#개인-투자-자산-및-포트폴리오-종합-관리)과 [분석 명세](specs/analytics-spec.md#보유-자산-평가)를 따르고 Analytics 단독으로는 `cd analytics`, `python -m holdings_performance --request 요청.json`으로 평가를 확인할 수 있습니다([요청 형식](analytics/README.md#보유-자산-평가)).

조건을 확정하면 위험 분석 아래에 **편입 성과 비교**도 나타납니다(위험 분석을 먼저 실행하지 않아도 됩니다). 비중 조정안, 현금 보유, 신규 종목 후보, 직접 입력한 조합을 최대 5개까지 추가한 뒤 **성과 비교 실행**을 선택하면 React가 `POST /api/analysis/comparison`을 호출하고, Spring Boot가 모든 종목의 지원 여부를 확인해 Python Analytics의 `POST /portfolio-comparison`으로 전달합니다. 기존 조합과 모든 비교 조합이 같은 거래일의 분할조정 종가(배당 제외)로 일별 목표 비중을 유지한다고 가정해 누적 수익률·연환산 변동성·최대 낙폭을 비교하고 차이를 %p로 보여줍니다. 후보 편입은 같은 비중의 현금과 비교해 위험 자산 비중 감소 효과와 신규 종목의 추가 효과를 나눕니다. 위험 분석과 같은 Alpaca 자격 증명이 필요하며 규칙은 [분석 명세](specs/analytics-spec.md#포트폴리오-편입-성과-비교)를 따릅니다. Analytics 단독으로는 `cd analytics`, `python -m portfolio_comparison --request 요청.json`으로 같은 계산을 확인할 수 있습니다.

`#/portfolios`의 **변경 이력**(`#/portfolios/history`)은 포트폴리오를 저장할 때마다 그 시점의 이름과 종목·비중·수량을 사유(직접 수정·거래·리밸런싱·정정·전환·재분석 승인)와 메모와 함께 남기고, 현재 구성과 따로 최신순으로 보여줍니다. 이력의 **변경 후 성과 보기**는 변경 직전 구성을 그대로 두었을 때와 변경 시각 직전 종가부터 다음 변경(또는 최근 완료 거래일)까지 비교하며, 변경 이후 거래일이 21일 미만이면 비교하지 않고 이유를 안내합니다(Spring Boot가 이력으로 요청을 만들어 Python `POST /portfolio-followup`을 호출하므로 Alpaca 자격 증명이 필요합니다). 투자 계획의 **재분석**(`#/portfolios/reanalysis`)은 목표 비중을 투자 성향별 추천 규칙으로 다시 평가해 세 유형의 제안과 현재 목표를 비교하며, 승인한 유형으로만 목표가 바뀌고 거절하면 그대로 유지합니다. 자동 목표 변경과 자동 매매는 없고 과거 성과는 미래 수익을 보장하지 않습니다. 규칙은 [요구사항](specs/requirements.md#포트폴리오-재분석변경-이력-및-사후-성과-검증)과 [분석 명세](specs/analytics-spec.md#포트폴리오-사후-성과-검증)를 따르며 새 환경 변수는 없습니다.

포트폴리오 분석의 **포트폴리오 백테스트**에서는 공통 기간에 초기 투자금·월 투자금·종목 비중·리밸런싱 주기가 다른 조합을 비교합니다. 투자 성향별 추천의 결과에서도 조합을 가져올 수 있습니다. 기존 Alpaca IEX 자격 증명을 사용하며 모든 종목에 완료 거래일 21일 이상의 가격이 필요합니다. 자산 가치, 투자 원금, 손익, 시간가중 수익률과 최대 낙폭을 보여줍니다. [분석 명세](specs/analytics-spec.md#포트폴리오-백테스트)

백엔드 빌드와 테스트는 `backend/`에서 Windows PowerShell의 `.\gradlew.bat clean build` 또는 macOS·Linux의 `./gradlew clean build`로 실행합니다. 테스트만 실행하려면 Wrapper에 `test`를 전달합니다. 프론트엔드 타입 검사는 `frontend/`에서 `npm run typecheck`로 실행합니다. `npm run build`는 타입 검사와 Vite 프로덕션 빌드를 순서대로 실행합니다.

### PR 품질 검사

GitHub Actions의 `QuantPilot required CI`는 Spring, React, Python 작업이 모두 성공했을 때 통과합니다. 로컬에서도 같은 명령을 실행합니다.

| 구성 요소 | 작업 위치 | 검사 |
|---|---|---|
| Spring | `backend/` | `./gradlew build jacocoTestReport` 또는 Windows의 `.\gradlew.bat build jacocoTestReport`. Checkstyle, 컴파일, 테스트를 실행하고 `build/reports/jacoco/test/html/`에 커버리지 보고서를 생성합니다. PostgreSQL 테스트는 Docker 엔진이 필요합니다. |
| React | `frontend/` | `npm ci` 후 `npm run lint`, `npm run format:check`, `npm test`, `npm run build`. `npm run format`으로 TypeScript 소스를 정리할 수 있습니다. |
| Python | `analytics/` | [Analytics 로컬 품질 검사](analytics/README.md#로컬-품질-검사)의 Ruff, mypy, 단위·CLI 테스트를 실행합니다. |

### PostgreSQL 개발 환경

Docker Compose와 실행 중인 Docker 엔진이 필요합니다. 저장소 루트에 `.env`가 없으면 [예시 파일](.env.example)을 `.env`로 복사합니다. 새 DB에는 로컬 전용 암호를 생성해 `SPRING_DATASOURCE_PASSWORD`에 넣고, 기존 DB 볼륨이 있으면 처음 설정한 암호를 그대로 사용합니다. 값에 공백, `#`, `$`가 있으면 작은따옴표로 감싸고 한 줄에 작성합니다. 실제 `.env`는 Git에서 제외됩니다.

저장소 루트에서 PostgreSQL을 시작합니다.

```sh
docker compose up -d --wait postgres
```

이어서 같은 위치에서 PostgreSQL을 사용하는 Spring Boot를 시작합니다.

```sh
node scripts/run-local-postgres.mjs
```

두 명령은 모두 루트 `.env`를 사용하며 셸에 같은 이름의 변수가 있으면 셸 값이 우선합니다. `QUANTPILOT_DB_PORT`의 기본값은 `5432`입니다. 포트가 사용 중이면 `.env`에서 한 번 변경해 두 명령에 적용합니다. Spring Boot의 JDBC URL과 사용자명은 필요할 때 기존 셸 변수 `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`으로 지정할 수 있습니다.

React와 Python 합성 예제는 위 실행 표를 따릅니다. Vite는 프론트엔드 디렉터리에서 실행하며 루트 `.env`를 읽지 않습니다. 실제 Alpaca 데이터 사용 방법은 [Analytics 안내](analytics/README.md#iex-일봉-수집)를 참고합니다. `docker compose down`으로 컨테이너를 내려도 데이터는 볼륨에 남습니다.

Flyway는 `backend/src/main/resources/db/migration/`의 SQL을 적용합니다. 새 테이블은 `quantpilot` 스키마에 추가하고, 적용된 파일에 변경이 필요하면 새 버전의 마이그레이션을 만듭니다. Hibernate는 매핑을 검증합니다. 기본 합성 분석 실행은 위 실행 표대로 사용할 수 있습니다. 백엔드 전체 테스트는 Docker 엔진에서 테스트 전용 PostgreSQL을 시작하므로 별도 Compose 인스턴스가 필요하지 않습니다.

기본 개발 브랜치는 `develop`, 안정 버전 브랜치는 `main`입니다. [Hansam 프로젝트 설정](hansam.yaml)은 [Jira QP 보드](https://marcel615.atlassian.net/jira/software/projects/QP/boards/35)와 연결합니다. 날짜별 개발 기록은 [Confluence 프로젝트 논의](https://marcel615.atlassian.net/wiki/spaces/QP/pages/6488065)에서 확인합니다.

기능의 완료 조건에 필요한 명세·Analytics 변경을 같은 Jira Task와 PR에서 처리합니다. 공식 명세는 승인 후 같은 PR에 반영합니다. Task·Epic별 설계 결정과 계약 변경 협의는 [기획 및 설계](https://marcel615.atlassian.net/wiki/spaces/QP/pages/4161542), 운영 흐름은 [프로젝트 안내](https://marcel615.atlassian.net/wiki/spaces/QP/pages/3866634)에서 확인합니다.


### 이메일 인증 회원가입

설정 화면의 **이메일로 회원가입**(`#/signup`)에서 이메일 인증번호를 받아 계정을 만듭니다. 인증 메일은 로컬 개발용 [Mailpit](https://mailpit.axllent.org/)이 받아 보관하므로 실제 메일은 발송되지 않습니다. Docker Compose 전체 실행(`docker compose up -d --build --wait`)에는 Mailpit이 포함되며, 메일은 `http://127.0.0.1:8025`(`QUANTPILOT_MAIL_UI_PORT`로 변경)에서 확인합니다.

호스트에서 Spring Boot를 실행할 때는 PostgreSQL, Mailpit과 Redis를 함께 시작합니다. 회원가입과 로그인 API는 `postgres` 프로필에서만 동작하며 SMTP 기본 주소는 `127.0.0.1:1025`입니다.

```sh
docker compose up -d --wait postgres mailpit redis
node scripts/run-local-postgres.mjs
```

실제 SMTP 서버로 보내려면 `SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`, `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD`, `SPRING_MAIL_PROPERTIES_MAIL_SMTP_AUTH`, `SPRING_MAIL_PROPERTIES_MAIL_SMTP_STARTTLS_ENABLE`를 지정하고 발신 주소는 `QUANTPILOT_AUTH_SIGNUP_MAIL_FROM`으로 지정합니다. Compose는 루트 `.env`에서, `scripts/run-local-postgres.mjs`는 셸 환경 변수에서 읽습니다. 인증번호·토큰 규칙과 오류는 [인증 정책](specs/auth-policy.md#회원가입-이메일-인증)과 [OpenAPI](specs/openapi.yaml)를 따릅니다.

### 로그인과 로그아웃

사이드바의 **로그인**(`#/login`)에서 가입한 이메일과 비밀번호로 로그인합니다. **로그인 유지**를 선택하면 브라우저를 닫아도 14일 동안 로그인이 유지되고, 선택하지 않으면 브라우저를 닫거나 30분 동안 사용하지 않을 때 로그아웃됩니다. 로그인하면 사이드바에 닉네임이 표시되며 **설정**에서 현재 기기 또는 모든 기기에서 로그아웃할 수 있습니다.

로그인 세션과 로그인 실패 횟수는 Redis에 저장합니다. Docker Compose 전체 실행에는 Redis가 포함되며, 호스트 실행은 위 명령처럼 `redis`를 함께 시작합니다. 포트 6379가 사용 중이면 루트 `.env`의 `QUANTPILOT_REDIS_PORT`를 바꿉니다. Redis를 재시작하면 모든 로그인이 끝납니다. HTTPS로 서비스할 때는 `QUANTPILOT_AUTH_SECURE_COOKIES=true`로 세션·CSRF 쿠키를 HTTPS에서만 보내게 합니다.

공개 API(시장·분석·예제·회원가입·로그인)를 뺀 API는 로그인이 필요하며, 로그인·로그아웃처럼 세션을 쓰는 상태 변경 요청에는 CSRF 토큰 헤더가 필요합니다. 세션·쿠키·실패 제한 규칙은 [인증 정책](specs/auth-policy.md)과 [OpenAPI](specs/openapi.yaml)를 따릅니다.

### 시장·종목 탐색

Spring Boot와 React를 실행한 뒤 시장·종목 메뉴에서 종목명·티커를 검색할 수 있습니다. 종목 상세 또는 분석 화면에서 분석 대상을 선택할 수 있습니다. 검색은 [FinanceDatabase](https://github.com/JerBouma/FinanceDatabase)의 미국 거래소 주식·ETF 메타데이터를 사용합니다. 서버가 최초 요청 때 동일 커밋의 파일을 함께 읽어 메모리에 보관합니다. 공급원 연결 실패는 화면에 안내하며 잠시 후 다시 시도할 수 있습니다. 분류 미제공 종목은 전체 검색 결과에 표시합니다. 데이터 출처는 [FinanceDatabase MIT 라이선스](https://github.com/JerBouma/FinanceDatabase/blob/ddb8432236b4ca145cefd505e44fb748eefd58b5/LICENSE)와 [고정 스냅샷](https://github.com/JerBouma/FinanceDatabase/tree/ddb8432236b4ca145cefd505e44fb748eefd58b5/database)에서 확인할 수 있습니다.

공개 가격·등락률·거래량·지수는 TradingView 공식 위젯으로 표시합니다. 지수는 나스닥 100, 나스닥 종합, NYSE 종합, VIX를 표시합니다. 데이터는 종목에 따라 지연되며 무료 위젯의 지원 범위를 따릅니다. 기존 Alpaca 설정은 내부 Analytics 실행에 사용합니다.

### 계정 관리와 비밀번호 재설정

로그인한 뒤 **설정**의 **계정 관리**(`#/settings/account`)에서 닉네임을 바꾸고 현재 비밀번호를 확인한 뒤 비밀번호를 바꿉니다. 비밀번호를 바꾸면 이 기기를 뺀 다른 기기는 로그아웃됩니다.

비밀번호를 잊었으면 로그인 화면의 **비밀번호 재설정**(`#/password-reset`)에서 가입한 이메일로 인증번호를 받아 새 비밀번호를 정합니다. 재설정하면 모든 기기에서 로그아웃되므로 새 비밀번호로 다시 로그인합니다. 로컬에서는 인증 메일을 Mailpit(`http://127.0.0.1:8025`)에서 확인하며, 인증번호 유효 시간·횟수 제한과 발신 주소 설정은 회원가입과 같습니다. 정책과 오류는 [인증 정책](specs/auth-policy.md#내-정보와-비밀번호)과 [OpenAPI](specs/openapi.yaml)를 따릅니다.
