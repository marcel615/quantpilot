# QuantPilot

가격 데이터 수집과 예측·방어 자산 연구를 위한 Python 프로젝트입니다.

| 경로 | 내용 |
|---|---|
| [specs/](specs/) | [요구사항](specs/requirements.md), [분석 명세](specs/analytics-spec.md), [OpenAPI](specs/openapi.yaml), [인증](specs/auth-policy.md), [데이터 모델](specs/schema.dbml), [UI](specs/ui-spec.md) |
| [analytics/](analytics/) | 데이터 수집, 예측, 방어 ETF 분석, 재현 명령과 테스트 |
| [docs/](docs/) | [현재 작업](docs/current-task.md) |

Python 3.12에서 `analytics/`로 이동해 `python -m pip install -r requirements.txt`와 `python -m unittest discover -s tests -v`를 실행합니다. 데이터 제공자 연결과 로컬 산출물 경로는 [Analytics 안내](analytics/README.md)를 참고합니다.

기본 개발 브랜치는 `develop`, 안정 버전 브랜치는 `main`입니다. [Hansam 프로젝트 설정](hansam.yaml)은 [Jira QP 보드](https://marcel615.atlassian.net/jira/software/projects/QP/boards/35)와 연결합니다. 날짜별 개발 기록은 [Confluence 프로젝트 논의](https://marcel615.atlassian.net/wiki/spaces/QP/pages/6488065)에서 확인합니다.

기능의 완료 조건에 필요한 명세·Analytics 변경을 같은 Jira Task와 PR에서 처리합니다. 공식 명세는 승인 후 같은 PR에 반영합니다. Task·Epic별 설계 결정과 계약 변경 협의는 [기획 및 설계](https://marcel615.atlassian.net/wiki/spaces/QP/pages/4161542), 운영 흐름은 [프로젝트 안내](https://marcel615.atlassian.net/wiki/spaces/QP/pages/3866634)에서 확인합니다.
