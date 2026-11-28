# 저장소 이관 기록

## 기준점

| 원본 저장소 | 기준 브랜치 | SHA |
|---|---|---|
| [Specs](https://github.com/marcel615/quantpilot-specs) | `main` | `8178aa64543a93c4049354b7e52c4a54a03e478e` |
| [Analytics](https://github.com/marcel615/quantpilot-analytics) | `develop` | `ddf9abbe038045b7ef2ef8662248509fe83938db` |

최초 이관 커밋은 두 기준 커밋을 부모로 연결합니다. 공식 명세는 기본 브랜치 `develop`의 [specs/](../specs/)를 기준으로 확인합니다. 이관 전에는 `git show <원본 SHA>:<당시 경로>`로 조회할 수 있습니다.

## 브랜치와 PR 이력

| 영역 | 원본 브랜치 | SHA | 보존 태그 |
|---|---|---|---|
| specs | `codex/QP-12-multi-holding-downside` | `6433b51446a242a778b521e77e520b5a9dc0e039` | `legacy-branch/specs/codex/QP-12-multi-holding-downside` |
| specs | `codex/QP-14-etf-weight-walk-forward` | `58008247167eed3f95c40d3f8cf10af026071b92` | `legacy-branch/specs/codex/QP-14-etf-weight-walk-forward` |
| specs | `codex/QP-15-expanded-defensive-etf-universe` | `f1125c2866c7c589aa04079aec3e498eb2083dea` | `legacy-branch/specs/codex/QP-15-expanded-defensive-etf-universe` |
| specs | `codex/QP-17-holding-period-etf-spec` | `efbd4346974f98b5d93c52e5989321273239db7a` | `legacy-branch/specs/codex/QP-17-holding-period-etf-spec` |
| specs | `codex/QP-9-forecast-experiment-spec` | `53a0ec90fdc158e26433fd7fbcfbfa6cd44ff954` | `legacy-branch/specs/codex/QP-9-forecast-experiment-spec` |
| specs | `codex/qp-10-downside-comparison-spec` | `30317f78699f3f2f4e187d6c4c78c6fd92cb3c23` | `legacy-branch/specs/codex/qp-10-downside-comparison-spec` |
| specs | `codex/qp-5-price-data-spec` | `784a2b846e569d7b7474aad2b9345e3433001d64` | `legacy-branch/specs/codex/qp-5-price-data-spec` |
| specs | `main` | `8178aa64543a93c4049354b7e52c4a54a03e478e` | `legacy-branch/specs/main` |
| analytics | `codex/QP-1-downside-candidate-comparison` | `28cba59602c73473231e9acf17a18737b4740afc` | `legacy-branch/analytics/codex/QP-1-downside-candidate-comparison` |
| analytics | `codex/QP-11-multi-holding-downside` | `fdb2fe6293ae76eee52a711d70b5569879a9b161` | `legacy-branch/analytics/codex/QP-11-multi-holding-downside` |
| analytics | `codex/QP-16-holding-period-etf` | `085f1f196079d419891e32fd9d39f675f9a975a3` | `legacy-branch/analytics/codex/QP-16-holding-period-etf` |
| analytics | `codex/QP-4-etf-weight-walk-forward` | `779ff0cb17cd39d8a2e90965715ede123a82d117` | `legacy-branch/analytics/codex/QP-4-etf-weight-walk-forward` |
| analytics | `codex/QP-6-expanded-defensive-etf-universe` | `15577fbcd7258f610930e5ba5423c76b9b909438` | `legacy-branch/analytics/codex/QP-6-expanded-defensive-etf-universe` |
| analytics | `develop` | `ddf9abbe038045b7ef2ef8662248509fe83938db` | `legacy-branch/analytics/develop` |
| analytics | `main` | `efbe17eaacf86113f40b83004a50b3417919d5eb` | `legacy-branch/analytics/main` |

기존 브랜치에서 접근할 수 없는 PR 커밋은 `legacy-pr/<영역>/<PR 번호>` 태그에서 조회합니다. 리뷰·댓글·번호는 [Specs의 기존 PR](https://github.com/marcel615/quantpilot-specs/pulls?q=is%3Apr)과 [Analytics의 기존 PR](https://github.com/marcel615/quantpilot-analytics/pulls?q=is%3Apr)에서 확인합니다.

## 작업 기록과 로컬 산출물

현재 작업 문서와 기존 월별 Devlog, 예측 실험 기록을 루트 `docs/`에 보존했습니다. 기존 Jira 키·작업 관계와 Confluence 페이지는 같은 위치에서 관리합니다. 연구 자료와 실험 산출물은 Git이 제외하는 `analytics/.local/`에서 사용합니다. Alpaca 자격 증명은 실행 환경을 통해 제공하고 저장소에 게시하지 않습니다.
