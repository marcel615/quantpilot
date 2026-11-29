# quantpilot-specs

QuantPilot의 요구사항과 분석·API·인증·데이터 모델·UI 명세를 관리한다. 각 문서는 검토와 승인을 거쳐 공식 기준으로 사용한다.

## 명세

- [요구사항](requirements.md)
- [분석 명세](analytics-spec.md)
- [API 명세](openapi.yaml)
- [인증·세션 정책](auth-policy.md)
- [데이터 모델](schema.dbml)
- [UI 명세](ui-spec.md)

승인된 명세 변경은 해당 Jira Task의 완료 조건에 필요한 구현·검증과 같은 PR에 담는다. 작업은 [Jira QP 보드](https://marcel615.atlassian.net/jira/software/projects/QP/boards/35)에서 추적한다. 기획과 설계 결정은 [Confluence 프로젝트 안내](https://marcel615.atlassian.net/wiki/spaces/QP/pages/3866634/QuantPilot)를 기준으로 찾는다. 공식 원본 경로와 외부 서비스 연결은 [Hansam 프로젝트 설정](../hansam.yaml)에서 확인한다.
