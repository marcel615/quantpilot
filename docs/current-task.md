# 현재 작업

## 범위와 판단

- Jira: [QP-30](https://marcel615.atlassian.net/browse/QP-30) 선택 포트폴리오의 위험·수익률 분석 (후보 13번). 설계 기록: [Confluence](https://marcel615.atlassian.net/wiki/spaces/QP/pages/12320784)
- 목표: 확정된 분석 조건으로 수익률·변동성·급락일·동반 하락·최대 낙폭·상관관계·업종 집중도를 Alpaca IEX 일봉에서 계산해 React에 표시한다. React → `POST /api/analysis/risk` → Analytics `POST /portfolio-risk`.
- 수용 조건과 계산 기준은 Jira 본문 `상세화 결과`를 따른다. 기준 브랜치 `develop` SHA `ac3b966`.
- 계약 변경(호환 추가): `specs/analytics-spec.md`, `specs/openapi.yaml`, `specs/ui-spec.md`.

## 진행과 검증

- 브랜치: `feature/QP-30-portfolio-risk-analysis`. 단계: 구현·검증 완료, 독립 리뷰와 PR 진행.
- 구현: Analytics `portfolio_risk`(순수 계산 `metrics.py`, 가격 조회 `service.py`, CLI), `POST /portfolio-risk`; Spring `POST /api/analysis/risk`(긴 읽기 제한 `quantpilot.analysis-risk-timeout`, 새 오류 코드 `ANALYSIS_INSUFFICIENT_DATA`·`ANALYSIS_DATA_SOURCE_UNAVAILABLE`); React `RiskAnalysis`. 위험 분석은 확정 비중을 `MANUAL`로 다시 보낸다. Compose가 Alpaca 자격 증명을 Analytics에 전달하고 nginx는 위험 분석 경로의 읽기 제한을 130초로 둔다.
- 자동 검증: Analytics ruff·mypy·단위·검증 테스트, Spring 전체 빌드, React lint·format·test·build.
- 실제 검증: 루트 `.env`의 Alpaca 자격 증명으로 CLI를 실행하고 NVDA 일봉 255개와 누적 수익률을 공급원 원본과 대조했다. Compose 전체(React nginx → Spring → Analytics → Alpaca)에서 3종목 결과, 가격 부족(ARM의 상장 전 기간), 공급원 거부(잘못된 키), Analytics 중지를 확인하고 브라우저로 결과 화면을 확인했다.
