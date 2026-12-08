# 현재 작업

## 범위와 판단

- [QP-33](https://marcel615.atlassian.net/browse/QP-33) 세션 기반 로그인·로그아웃 및 인증·인가. 범위·수용 조건 1~8은 Jira 본문 `상세화 결과`.
- 설계: [Confluence QP-33 설계](https://marcel615.atlassian.net/wiki/spaces/QP/pages/12779521). 기준 develop 3aa0a19. 공식 명세는 같은 PR에서 `specs/auth-policy.md`, `openapi.yaml`, `requirements.md`, `ui-spec.md`를 갱신한다.
- 개발 사이클 qp-run-20261208-r2-926f54d7 회차 1의 위임으로 착수했다.

## 진행과 검증

- 브랜치 `feature/QP-33-session-login`. 백엔드·프론트엔드·Compose·명세 구현 완료.
- 통과: `backend/` `gradlew build jacocoTestReport`(SessionControllerTest 18건 포함), `frontend/` lint·format:check·test(52건)·build.
- 남은 일: Compose 전체 실행 후 브라우저 수용 조건 8 확인, 독립 리뷰, PR.
