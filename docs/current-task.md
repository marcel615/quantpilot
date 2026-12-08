# 현재 작업

## 범위와 판단

- [QP-33](https://marcel615.atlassian.net/browse/QP-33) 세션 기반 로그인·로그아웃 및 인증·인가. 범위·수용 조건 1~8은 Jira 본문 `상세화 결과`.
- 설계: [Confluence QP-33 설계](https://marcel615.atlassian.net/wiki/spaces/QP/pages/12779521). 기준 develop 3aa0a19. 공식 명세는 같은 PR에서 `specs/auth-policy.md`, `openapi.yaml`, `requirements.md`, `ui-spec.md`를 갱신한다.
- 개발 사이클 qp-run-20261208-r2-926f54d7 회차 1의 위임으로 착수했다.

## 진행과 검증

- 브랜치 `feature/QP-33-session-login`. 백엔드·프론트엔드·Compose·명세 구현 완료.
- 통과: `backend/` `gradlew build jacocoTestReport`(SessionControllerTest 18건 포함), `frontend/` lint·format:check·test(53건)·build.
- Compose 전체 실행·브라우저 두 격리 프로필로 수용 조건 8 확인: 로그인 표시, 새로고침 유지, 로그인 유지 쿠키 14일·일반 세션 쿠키, 현재 기기 로그아웃은 다른 기기 유지, 모든 기기 로그아웃, 실패 메시지와 입력 유지.
- 브라우저 검증에서 다른 기기의 모든 기기 로그아웃 뒤 로그인 화면이 이전 로그인 상태를 보이던 결함을 찾아, 계정 화면을 열 때와 탭이 다시 보일 때 로그인 상태를 재확인하도록 수정하고 회귀 테스트를 추가했다.
- 남은 일: 독립 리뷰, PR.
