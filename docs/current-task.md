# Current Task

## QP-19 실행 및 검증 환경 구축

- [QP-19](https://marcel615.atlassian.net/browse/QP-19)의 범위와 착수는 사용자 직접 승인을 확인했다. `codex/QP-19-runtime-verification`에서 Analytics 검증 코드와 안내를 변경한다.
- 기준은 `develop`의 `476a6d13021b157d67817df3a33fff5ebd879b56`과 같은 SHA의 [공식 명세](https://github.com/marcel615/quantpilot/tree/476a6d13021b157d67817df3a33fff5ebd879b56/specs)다. 제품 코드·알고리즘·공식 계약·CI 정책을 유지한다.
- 루프백 합성 공급자와 격리된 CLI에서 수집·CSV 발행·예측 모델·하락 방어 보고서를 확인한다. 독립 기대값과 날짜 경계, 입력 오류·공급자 오류·파일 발행 실패를 대조한다.

## QP-18 구조적 품질 보장 환경 구축

- [QP-18](https://marcel615.atlassian.net/browse/QP-18)은 사용자 직접 범위·착수 승인을 받았다. `codex/QP-18-structural-quality`에서 Analytics 로컬 검사와 문서를 변경한다.
- [기준 develop의 명세](https://github.com/marcel615/quantpilot/tree/f043457f20bbb58e4b8bc76cd5f0f4d82ae6796c/specs)와 기존 코드를 대조했다. 분석 알고리즘, 공식 계약, CI·저장소 운영 정책은 변경 범위 밖이다.
- Ruff는 기존 코드가 통과하는 기본 오류 규칙을 검사한다. 기존 unittest에 수집→실험 정적 역의존, 실험 상호 의존, CLI 경계와 합성 데이터의 형식·시간 순서·미래 입력 독립성을 추가한다. 기존 수집·분석·저장 회귀와 대표 위반으로 검사한다.

## QP-16 전체 보유 기간 기준 방어 ETF 재평가

- [Analytics 작업](https://marcel615.atlassian.net/browse/QP-16) · [명세 작업](https://marcel615.atlassian.net/browse/QP-17) · [공식 명세](https://github.com/marcel615/quantpilot-specs/blob/8178aa64543a93c4049354b7e52c4a54a03e478e/docs/analytics-spec.md#전체-보유-기간-기준-방어-etf-재평가)
- QP-6의 수집 경로, 35개 목록, 거래일 구간과 10·15·20% 비중을 재사용한다. 이번 실험은 별도 CLI 모드로 실행한다.
- 선정 기간의 전체 일수익률에서 동일 비중 가상 현금 대비 수익률과 최대 낙폭을 비교한다. 선정 결과는 다음 검증 기간에 고정하고 급락일 지표를 보조로 표시한다.
- 합성 시계열로 결측·경계·동률·기간 격리와 CLI를 확인한다. 전체 테스트 후 동일 IEX 요청의 집계와 입력 식별값을 두 번 대조한다.
- “퀀트파일럿 사이클 1회 진행하자” 요청으로 착수, PR 생성과 조건부 병합이 위임되었다.
