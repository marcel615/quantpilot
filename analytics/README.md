# QuantPilot Analytics

현재 분석 기준은 [공식 분석 명세](../specs/analytics-spec.md)에서 관리한다. 아래 실험 링크는 당시 검증 기준을 가리킨다.

QuantPilot의 시장 데이터 처리, 투자 전략 백테스트, 분석 산출물을 관리한다.

- 구현 작업은 [Jira QP 보드](https://marcel615.atlassian.net/jira/software/projects/QP/boards/35)에서 `area:analytics` 라벨로 추적한다.
- 첫 가격 수집은 [공식 분석 명세](https://github.com/marcel615/quantpilot-specs/blob/49678e75e007333888e9ef413fc3fd78589e13e4/docs/analytics-spec.md)를 따른다.
- 개발 기준 브랜치와 Jira·Confluence 연결은 [Hansam 프로젝트 설정](../hansam.yaml)에서 확인한다.

## IEX 일봉 수집

Python 3.12에서 `analytics/`를 기준으로 실행한다. Windows에서 `America/New_York` 시간대 데이터가 없으면 `python -m pip install tzdata`로 설치한다.

Alpaca 대시보드의 Paper 계정에서 발급한 `APCA_API_KEY_ID`와 `APCA_API_SECRET_KEY`를 저장소 루트의 `.env`에 넣는다. 파일을 처음 만들 때는 [루트 예시](../.env.example)를 복사한다. CLI는 셸, 기존 `analytics/.env`, 루트 `.env` 순서로 확인하며 두 값을 같은 위치에서 읽는다. 한 곳에 둘 중 하나만 설정하면 두 값을 함께 설정해야 한다는 오류를 표시한다. 합성 분석 예제와 모의 테스트는 개인 자격 증명 없이 실행할 수 있다.

Alpaca Basic Paper의 IEX 피드와 Paper 거래일 달력을 사용한다. 두 조정 모드에서 정확한 입력 종목만 조회하며 과거 티커 매핑은 비활성화한다. 공급원 선정 근거와 합의 이력은 [QP-5 공급원 비교](https://marcel615.atlassian.net/wiki/spaces/QP/pages/3899708/QP-5)에 있다.

```text
python -m market_data --symbols NVDA SPY --start 2024-01-01 --end 2024-12-31 --check-2024-sample
```

시작일과 종료일은 뉴욕 거래일 기준으로 모두 포함한다. 명령은 504행과 NVDA 분할 전후 수용 조건을 메모리에서 검증한다. 다른 종목과 기간을 검증할 때는 `--check-2024-sample`을 생략한다.

계정의 저장 허용 범위와 보존 기간을 확인한 경우에만 개인 환경에서 `--save`를 추가한다. 저장 경로는 `.local/market-data/`다. 요청별 `latest` 파일이 가리키는 실행 디렉터리에 원천 `calendar.json`, `raw.json`, `split.json`과 정제 `prices.csv`, 재현 `metadata.json`이 있다. 실행 디렉터리는 기존 독자가 계속 사용할 수 있도록 보존한다. 보존 기간이 지난 디렉터리는 계정 조건에 맞춰 제거한다. 배포용 소스는 `git archive`처럼 추적 파일만 포함하는 방식으로 패키징한다.

## 포트폴리오 위험 분석

React 화면의 **위험 분석 실행**과 같은 계산을 터미널에서 확인한다. 위 수집 절차와 같은 Alpaca 자격 증명과 시간대 데이터가 필요하며, 가격은 저장하지 않고 메모리에서만 사용한다.

```text
python -m portfolio_risk --symbols NVDA SPY GLD --weights 50 30 20 --sectors NVDA=Technology SPY=Equity GLD=Commodities --start 2025-12-01 --end 2026-11-30
```

`--weights`를 생략하면 동일 비중이다. 조건 위반은 종료 코드 2, 가격 부족과 공급원 오류는 종료 코드 1이며 JSON 결과 또는 오류 목록을 출력한다. 뉴욕 기준 오늘의 진행 중 세션은 쓰지 않아 종료일이 오늘 이후이면 전날까지의 완료 거래일로 계산한다. 계산 규칙은 [분석 명세](../specs/analytics-spec.md#포트폴리오-위험-분석)를 따른다.

## 포트폴리오 편입 성과 비교

React 화면의 **비교 조합** 결과와 같은 계산을 터미널에서 확인한다. 확정된 조건과 비교 조합을 담은 JSON 파일이 필요하며 Alpaca 자격 증명은 위 수집 절차와 같다.

```text
python -m portfolio_comparison --request 요청.json
```

`요청.json`은 `POST /portfolio-comparison`의 본문과 같다. 위험 분석 조건(`symbols`, `period`, `riskTarget`, `weights`)에 `scenarios`를 더한다.

```json
{
  "symbols": ["NVDA", "SPY"],
  "period": {"startDate": "2025-12-01", "endDate": "2026-11-30"},
  "riskTarget": "MAX_DRAWDOWN",
  "weights": {"mode": "MANUAL", "allocations": [
    {"symbol": "NVDA", "weightPercent": 60}, {"symbol": "SPY", "weightPercent": 40}]},
  "scenarios": [
    {"name": "현금 20%", "type": "CASH", "cashPercent": 20},
    {"name": "GLD 10% 편입", "type": "CANDIDATE", "candidates": [{"symbol": "GLD", "weightPercent": 10}]}
  ]
}
```

조건 위반은 종료 코드 2, 가격 부족과 공급원 오류는 종료 코드 1이며 JSON 결과 또는 오류 내용을 출력한다. 모든 조합이 같은 거래일을 쓰고, 일별로 목표 비중을 유지하며 현금 수익률은 0이다. 계산 규칙은 [분석 명세](../specs/analytics-spec.md#포트폴리오-편입-성과-비교)를 따른다.

## 보유 자산 평가

React의 **성과·비중 관리** 화면과 같은 계산을 터미널에서 확인한다. 실제 투자의 수량·평균 매입가와 종목별 업종을 담은 JSON 파일이 필요하며 Alpaca 자격 증명은 위 수집 절차와 같다.

```text
python -m holdings_performance --request 요청.json
```

`요청.json`은 `POST /holdings-valuation`의 본문과 같다.

```json
{
  "portfolios": [
    {"id": "a", "name": "연금 계좌", "holdings": [
      {"symbol": "NVDA", "quantity": 3, "averagePrice": 100},
      {"symbol": "SPY", "quantity": 1.5, "averagePrice": 400.5}]}
  ],
  "sectors": {"NVDA": "Technology"}
}
```

최근 완료 거래일(14일 안의 종목별 마지막 종가)로 평가해 포트폴리오별·통합 평가금액, 미실현 손익, 수익률, 종목·업종 비중과 집중도를 JSON으로 출력한다. 가격이 없는 종목은 `unpriced`에 나열하고 합계에서 제외한다. 입력 위반은 종료 코드 2, 가격 조회 실패는 종료 코드 1이다. 계산 규칙은 [분석 명세](../specs/analytics-spec.md#보유-자산-평가)를 따르며 외부 연결 없이는 `python -m unittest discover -s tests -p test_holdings_performance.py`로 합성 가격 계산을 확인한다.

## 변경 후 사후 성과

React의 **변경 이력**에서 **변경 후 성과 보기**를 누르면 Spring Boot가 저장한 이력으로 만드는 요청과 같은 계산을 터미널에서 확인한다. Alpaca 자격 증명은 위 수집 절차와 같다.

```text
python -m portfolio_followup --request 요청.json
```

`요청.json`은 내부 `POST /portfolio-followup`의 본문과 같다. `basis`가 `WEIGHT`이면 종목별 `weightPercent`(합계 100), `QUANTITY`이면 `quantity`를 쓴다. `until`은 다음 변경 시각이며 생략하거나 null이면 최근 완료 거래일까지 비교한다.

```json
{
  "basis": "WEIGHT",
  "before": [{"symbol": "NVDA", "weightPercent": 60}, {"symbol": "SPY", "weightPercent": 40}],
  "after": [{"symbol": "NVDA", "weightPercent": 40}, {"symbol": "SPY", "weightPercent": 60}],
  "changedAt": "2026-11-02T15:00:00Z",
  "until": null
}
```

변경 시각 이전 마지막 종가를 기준일로 삼아 변경 전 구성을 그대로 둔 경우와 변경 후 구성을 같은 기간에 비교해 누적 수익률·연환산 변동성·최대 낙폭·차이(%p)와 기준일을 100으로 한 일별 가치를 JSON으로 출력한다. 변경 이후 거래일이 21일 미만이면 비교하지 않고 종료 코드 1로 알린다. 규칙은 [분석 명세](../specs/analytics-spec.md#포트폴리오-사후-성과-검증)를 따른다.

## 로컬 품질 검사

Python 3.12로 `analytics/`에서 실행한다. Windows에 뉴욕 시간대 데이터가 없으면 위의 `tzdata` 안내를 따른다.

```text
python -m pip install -r requirements-dev.txt
python -m ruff check .
python -m ruff format --check analysis_demo.py analysis_service conditions market_data/sample.py portfolio_risk/metrics.py portfolio_comparison portfolio_followup portfolio_recommendations holdings_performance
python -m mypy
python -m unittest discover -s tests -v
python -m unittest discover -s verification -v
```

Ruff 린트는 프로젝트의 Python 파일 전체를 확인합니다. 포맷과 엄격한 타입 검사는 HTTP 진입점, 분석 조건, 포트폴리오 위험·편입 성과 비교 계산 및 CLI 공용 검증 코드에 적용합니다. 구조 테스트는 계산·수집 패키지의 역방향 의존과 CLI 진입점으로의 import를 검사합니다. 동적 import는 이 검사 범위 밖입니다.

합성 데이터로 페이지 처리·정제·재실행, 입력과 거래일의 무결성, 산출물 보존을 검증한다. 학습·검증·평가 구간 분리와 기준일 이후 유효한 가격·거래량을 바꿔도 과거 예측이 유지되는지 검사한다. 이 검사에는 네트워크나 계정이 필요하지 않다.

## 격리된 CLI 실행 검증

위 Python 3.12 환경에서 `analytics/`를 기준으로 실행한다. `America/New_York`을 찾을 수 없는 환경에서는 `python -m pip install tzdata`로 시간대 데이터를 설치한다.

```sh
python -m unittest discover -s verification -v
```

검사마다 제품 모듈을 새 임시 디렉터리에 복사한다. 서브프로세스에서 실제 CLI 진입점을 실행하되 공급자 URL을 임시 포트의 루프백 HTTP 서버로 바꾼다. 가상 자격 증명과 합성 가격만 사용한다. CSV, 모델과 임시 파일은 검사 종료 시 정리된다.

- `market_data --save`는 두 조정 모드의 페이지, 중복 제거, 뉴욕 거래일, 정렬된 CSV와 발행 파일을 확인한다. 공급자 503은 직전 정상 발행을 보존해야 하고, `latest`를 디렉터리로 막아 일으킨 파일시스템 실패는 이전 세대를 보존하고 미완료 세대를 정리해야 한다.
- `forecast train`과 `forecast predict`는 기간별 표본 수, 상수 종가의 0 수익률과 0 MAE, 모델 재저장, 기준일 요청 경계와 미래 행 거절을 확인한다.
- `downside`는 두 거래일의 보유·현금·후보 조합을 손계산 값과 대조한다. 검증 기간만 교란하면 선정 결과는 유지되고 검증 지표가 바뀌어야 한다.

종료 코드와 JSON 요약을 콘솔에서 확인한다. 요약에는 합성 사례의 행 수·해시·계산값·실패 상태만 포함된다. 실제 Alpaca 계정, 이용 권한과 실데이터는 별도 검증 범위다.

## 일봉 수익률 예측 실험

실험 조건·결과·재현 근거는 Hansam의 `development-feedback`으로 `개발 및 개선 기록` 아래의 날짜별 페이지에 기록한다. `개발 및 개선 기록`은 [Confluence 프로젝트 기록](https://marcel615.atlassian.net/wiki/spaces/QP/pages/6488065) 아래에 있다. 기존 예측 실험은 [2026-11-24 기록](https://marcel615.atlassian.net/wiki/spaces/QP/pages/9240578)에서 확인한다.

[QP-8](https://marcel615.atlassian.net/browse/QP-8)은 NVDA·SPY의 2024년 IEX 일봉으로 뉴욕 장 마감 시점의 다음 거래일 수익률을 예측한다. [공식 분석 명세](https://github.com/marcel615/quantpilot-specs/blob/9ca53e9ed4f327d0b293bf43709f09a273be09fd/docs/analytics-spec.md#첫-일봉-기반-수익률-예측-실험)를 따른다.

Python 3.12에서 `python -m pip install -r requirements.txt`를 실행하고 위 수집 절차와 같은 Alpaca 자격 증명 및 시간대 데이터를 사용한다.

```text
python -m forecast train
python -m forecast predict --history-start 2024-11-01 --as-of 2025-01-02
```

학습 명령은 실제 가격 파일을 저장하지 않고 정제 일봉을 메모리에서 처리한다. 1–9월 표본으로 전처리와 모델을 적합하고, 10월 MAE로 리지 설정을 고른 뒤, 11–12월의 유효 행에서 0% 기준선과 비교한다. 리지 후보는 0.01, 0.1, 1, 10, 100이고, 동점이면 작은 값을 고른다. 오차 차이는 리지 MAE에서 기준선 MAE를 뺀 값이다.

모델과 재현 기록은 개인 환경의 `.local/forecast/model.json`에 저장된다. 예측 명령은 이 파일에서 모델을 읽고 지정한 기준일까지 확보한 이력으로 종목별 다음 거래일 예상 수익률을 JSON으로 출력한다. 수익률 0.01은 1%를 뜻한다. `--history-start`는 기준일 이전에 최소 20개 거래일을 포함하도록 설정한다.

`python -m unittest discover -s tests -v`는 합성 일봉으로 특징·목표 계산, 시간순 구간 경계, 평가 데이터 누출 방지 및 저장 모델 예측을 검증한다.

## NVDA 하락 방어 후보 비교

[QP-1](https://marcel615.atlassian.net/browse/QP-1)은 위와 같은 Alpaca 자격 증명으로 IEX 일봉을 메모리에서 읽는다. 후보 목록과 마지막으로 검증할 2026년 뉴욕 거래일을 지정한다. 다음 명령의 후보와 거래일은 사용 예시다.

```text
python -m downside --candidates SPY IEF GLD --end 2026-11-24
```

2016년부터 조회하고 입력 종목의 공통 시작일부터 2025년 마지막 거래일까지 후보를 선별한다. NVDA의 하위 10% 급락 경계와 선정 후보를 2026년 거래일에 그대로 적용한다. 검증 첫날 수익률에는 2025년 마지막 거래일 종가를 사용한다. 수익률은 배당을 제외한 분할조정 종가로 계산한다. 매일 NVDA 단독, NVDA 80%·현금 20%, NVDA 80%·후보 20%를 비교하며 현금 수익률과 거래 비용은 0이다.

JSON 결과에 후보별 선정 여부와 제외 사유, 기간, 입력 SHA-256, 급락일 표본 수, 조합별 누적 수익률·최대 낙폭·상승일과 급락일 평균을 표시한다. 수익률과 최대 낙폭은 소수로, 현금 대비 급락일 차이는 퍼센트포인트로 표시한다. 검증 급락일이 10일 이상일 때 현금 대비 차이가 양수인 후보를 집계한다. 필수 일봉을 확보하지 못하면 결과의 `status`에 `insufficient_data`가 표시되고 명령은 종료 코드 1을 반환한다. [공식 분석 명세](https://github.com/marcel615/quantpilot-specs/blob/2974ead957829dadca8103b6f77bdde9b455474c/docs/analytics-spec.md#보유-희망-종목-한-개의-하락-방어-후보-비교)

## 여러 보유 희망 종목의 하락 방어 후보 비교

[QP-11](https://marcel615.atlassian.net/browse/QP-11)은 두세 종목의 기준 포트폴리오를 지원한다. `--holdings`에 종목과 양의 비중을 합계 100으로 지정하고, 기준 종목과 겹치지 않는 후보 ETF를 입력한다. 다음은 첫 수용 검증 명령이다.

```text
python -m downside --holdings NVDA=50 SPY=50 --candidates QQQ XLP XLU IEF SHY GLD UUP --end 2026-11-24
```

[QP-3](https://marcel615.atlassian.net/browse/QP-3)의 별도 실험은 NVDA·SPY 각각 40%에 20% 가상 현금, 포트폴리오 ETF 하나 20%, 종목별 ETF 두 개 각 10%를 더한 조합을 비교한다. 선정 기간에서 고정한 ETF를 사용하며 같은 검증 급락일의 평균·최악 수익률, 누적 수익률과 최대 낙폭을 출력한다.

```bash
python -m downside --compare-allocations --candidates QQQ XLP XLU IEF SHY GLD UUP --end 2026-11-24
```

매 거래일 목표 비중으로 합산한 기준 포트폴리오 수익률로 급락일을 판단한다. 기존과 같은 비중으로 현금 또는 후보 ETF를 편입해 비교한다. JSON의 `holdings_percent`는 입력 비중을 문자열로 기록하며, `holding_only`는 기준 포트폴리오 전체의 성과를 담는다. [공식 분석 명세](https://github.com/marcel615/quantpilot-specs/blob/7d46cb83a9fe49af0cbababfe74c839951a90560/docs/analytics-spec.md#여러-보유-희망-종목의-하락-방어-후보-비교)

### 방어 ETF와 최소 편입 비중의 시점별 검증

[QP-4](https://marcel615.atlassian.net/browse/QP-4)는 NVDA와 고정 ETF 후보 7개로 2025년과 2026년의 검증 결과를 따로 출력한다. 앞선 연말까지의 자료에서 현금 대비 급락일 평균 수익률을 0.10%p 이상 개선하는 최소 ETF 비중(10%, 15%, 20%)을 찾고, 각 검증 기간에 선택을 고정한다.

```text
python -m downside --weight-study --candidates QQQ XLP XLU IEF SHY GLD UUP --end 2026-11-24
```

JSON의 `windows`에는 기간별 선택과 검증 상태, 급락일 표본 수, 기준·현금·ETF 조합의 성과가 담긴다. 적합 후보가 없으면 NVDA 기준 성과만 표시한다. `validation_target_met`은 평가에 충분한 표본이 있을 때 목표 달성 여부를 나타낸다. [공식 분석 명세](https://github.com/marcel615/quantpilot-specs/blob/4b98783213447210368a591b4ea2a0cd1b910837/docs/analytics-spec.md#방어-etf와-최소-편입-비중의-시점별-검증)

### 방어 ETF 후보군 확대 비교

[QP-6](https://marcel615.atlassian.net/browse/QP-6)은 동일한 IEX 조회를 사용해 기존 ETF 7개와 이를 포함한 고정 후보 35개를 각각 평가한다.

```text
python -m downside --expanded-weight-study --end 2026-11-24
```

JSON의 `baseline`과 `expanded`에 각 후보군의 시점별 선정·검증 결과와 제외 사유가 담긴다. 두 후보군은 같은 규칙으로 공통 선정 시작일을 각각 계산한다. `comparisons`에서 시작일 차이를 확인할 수 있다. 조회한 가격은 메모리에서 처리한다. [공식 분석 명세](https://github.com/marcel615/quantpilot-specs/blob/1202d3bd9d1a0eb82332e67acc1f208b16dc51ad/docs/analytics-spec.md#방어-etf-후보군-확대-비교)

## 전체 보유 기간 기준 방어 ETF 재평가

QP-16은 QP-6의 ETF 35개와 두 검증 구간에서 급락일 기준 대신 전체 거래일의 누적 주가 수익률과 최대 낙폭으로 후보를 선정한다.

```powershell
python -m downside --holding-period-study --end 2026-11-24
```

`windows`에 기간, ETF·비중별 선정 지표, 선택 결과와 고정된 이후 구간의 조합별 성과가 나온다. 급락일 지표와 표본 충족 여부도 표시한다.

다른 보유 희망 종목을 검증하려면 `--holding`에 미국 종목 티커를 대문자로 지정한다. 결과의 `holding`에 검증한 티커가 표시된다.

```powershell
python -m downside --holding-period-study --holding SPY --end 2026-11-24
```

선정 기간, 검증 구간, 비교 기준은 위 NVDA 실행과 같다. 지정한 종목이 고정 ETF 후보군에 포함되어 있으면 그 종목을 후보에서 제외한다.

## 방어 ETF 자체의 장기 주가 성과

[QP-36의 평가 기준](../specs/analytics-spec.md#방어-etf-자체의-장기-주가-성과)에 따라 최근 3년·5년 누적 주가 수익률과 최대 낙폭을 각 종목에 대해 계산한다. 위 IEX 수집 절차와 같은 자격 증명을 설정하고, 종료일은 장이 끝난 뉴욕 거래일을 지정한다. 조회한 가격은 메모리에서 처리한다.

```text
python -m downside --standalone-performance --candidates SPY IEF GLD --end 2026-11-24
```

JSON의 `windows`에서 기간·종목별 지표와 이력 부족 이유를 확인한다. 합성 입력 재현은 `python -m unittest discover -s verification -v`로 실행한다.

## 투자 성향별 추천 검증

Python 3.12에서 [IEX 일봉 수집](#iex-일봉-수집)의 자격 증명을 준비하고 `analytics/`에서 `python -m portfolio_recommendations`를 실행한다. SPY 100%의 2025년 가격으로 35개·50개 후보군에 [동일한 선정 규칙](../specs/analytics-spec.md#투자-성향별-포트폴리오-추천)을 적용한다. 시세는 저장하지 않는다. 외부 연결 없이 확인하려면 `python -m unittest discover -s tests -p test_portfolio_recommendations.py`를 실행한다.

2026-12-12에 두 번 조회한 결과는 같았다. 거래일별 티커·날짜·분할조정 종가를 티커와 날짜순으로 정렬한 입력 SHA-256은 `f8bca4ecf5619559653a11e39834dee0c4503b66c38943f01c42108f05de4bcc`다. 2025-01-02부터 10-20까지 199개 일간 수익률로 선정하고 12-31까지 이후 50개 수익률로 검증했다. 표의 차이는 검증 기간 중 동일 비중 현금 대비 %p다.

| 후보군 | 평가 가능 종목 | 통과 조합 | 유형 | 편입안 | 누적 수익률 차이 | 최대 낙폭 차이 |
| --- | ---: | ---: | --- | --- | ---: | ---: |
| 35 | 34 | 18 | 수익·균형 | GLD 20% | −0.259 | +0.115 |
| 50 | 49 | 30 | 수익·균형 | IAU 20% | −0.260 | +0.123 |
| 양쪽 | 각 군 위와 동일 | 각 군 위와 동일 | 안정 | IEF 20% | −0.281 | +0.094 |

두 군에서 기존 종목 SPY를 제외했다. 후보군 확대 후 통과 조합은 늘었지만 같은 자산에 노출되는 유사 ETF도 포함되어 독립적인 기회 수로 볼 수 없다. 선택지가 많을수록 표본 내 우연한 우수 성과를 고를 가능성이 있다. 이후 구간의 세 유형 모두 현금 대비 수익률이 낮고 최대 낙폭이 커졌다. 고정 후보군의 생존 편향, 단일 기준 종목과 짧은 검증 기간의 한계가 있어 다른 기간의 성과를 보장하지 않는다.
