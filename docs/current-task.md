# 현재 작업

## 범위와 판단

- Jira: [QP-43](https://marcel615.atlassian.net/browse/QP-43) 포트폴리오 편입 성과 비교 (후보 14번). 설계 기록: [Confluence](https://marcel615.atlassian.net/wiki/spaces/QP/pages/12353537/QP-43)
- 목표: 확정한 기존 조합을 가상 현금 편입·후보 자산 편입·비중 조정안·사용자 지정 조합과 같은 거래일에서 비교한다. React → `POST /api/analysis/comparison` → Analytics `POST /portfolio-comparison`.
- 수용 조건과 계산 기준은 Jira 본문 `상세화 결과`를 따른다. 기준 브랜치 `develop` SHA `3de9770`.
- 계약 변경(호환 추가): `specs/analytics-spec.md`, `specs/openapi.yaml`, `specs/ui-spec.md`.

## 진행과 검증

- 브랜치: `feature/QP-43-portfolio-comparison`. 단계: 구현·검증 완료, 독립 리뷰와 PR 진행.
- 구현: Analytics `portfolio_comparison`(시나리오 검증 `scenarios.py`, 지표·차이 `metrics.py`, 계산 `service.py`, CLI), `portfolio_risk`의 가격 조회를 `load_prices`로 분리해 공유; Spring `POST /api/analysis/comparison`(위험 분석과 같은 긴 읽기 제한과 오류 코드, 모든 조합의 종목 지원 여부 확인); React `PortfolioComparison`.
- 자동 검증: Analytics ruff·mypy·단위·검증 테스트, Spring 전체 빌드, React lint·format·test·build.
- 실제 검증: 합성 가격을 주는 임시 Analytics로 React(Vite) → Spring → Analytics 전 구간과 브라우저 화면(결과, 가격 부족, 입력 오류)을 확인했다. 실제 Alpaca 자격 증명이 없어 공급원 연동은 확인하지 못했다.
