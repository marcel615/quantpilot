# QuantPilot

가격 데이터 수집과 예측·방어 자산 연구를 위한 Python 프로젝트입니다.

| 경로 | 내용 |
|---|---|
| [specs/](specs/) | [요구사항](specs/requirements.md), [분석 명세](specs/analytics-spec.md), [OpenAPI](specs/openapi.yaml), [인증](specs/auth-policy.md), [데이터 모델](specs/schema.dbml), [UI](specs/ui-spec.md) |
| [analytics/](analytics/) | 데이터 수집, 예측, 방어 ETF 분석, 재현 명령과 테스트 |
| [docs/](docs/) | [현재 작업](docs/current-task.md), [작업 로그](docs/current-work-log.md), [예측 실험 기록](docs/forecast-experiments.md), [기존 개발 일지](docs/devlog/) |

Python 3.12에서 `analytics/`로 이동해 `python -m pip install -r requirements.txt`와 `python -m unittest discover -s tests -v`를 실행합니다. 데이터 제공자 연결과 로컬 산출물 경로는 [Analytics 안내](analytics/README.md)를 참고합니다.

기본 개발 브랜치는 `develop`, 안정 버전 브랜치는 `main`입니다. [루트 설정](ai-dlc.yaml)은 기존 [Jira QP 보드](https://marcel615.atlassian.net/jira/software/projects/QP/boards/35)와 [Confluence 프로젝트 논의](https://marcel615.atlassian.net/wiki/spaces/QP/pages/6488065)를 사용합니다. 원본 저장소와 보존 태그는 [이관 기록](docs/migration.md)에서 확인합니다.
