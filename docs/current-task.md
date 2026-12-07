# 현재 작업

## QP-42 Spring Controller 및 공통 예외 처리기 구현 관례 정비

- Jira: [QP-42](https://marcel615.atlassian.net/browse/QP-42) · 후보 `QP-CONF-8257541-43` · [상세 기획 9–10절](https://marcel615.atlassian.net/wiki/spaces/QP/pages/11272287)
- 브랜치 `feature/QP-42-spring-controller-handler-conventions`, 기준 `develop` c7ece14
- 목표: Controller와 `GlobalExceptionHandler`를 `public`으로 선언하고, `ResponseEntityExceptionHandler` 상속 없이 처리 대상 예외를 명시한 직접적인 `@ExceptionHandler`로 정비한다. 오류 응답 계약(`code`·`message`·`errors`, JSON Content-Type)과 프레임워크 상태·헤더는 그대로 유지한다.

### 설계·결정

- 상속으로 처리하던 MVC 예외 중 이 앱에서 도달 가능한 것(본문 읽기 실패, 필수·타입 불일치 파라미터, 404·405·406·415, `ResponseStatusException`)을 명시 핸들러로 옮긴다. 405 `Allow`·415 `Accept` 등 프레임워크 헤더는 Spring `ErrorResponse`의 `getHeaders()`로 보존한다.
- 상태·헤더를 프레임워크가 정하는 예외는 `handleFrameworkException` 하나로 모은다. 5xx 상태는 요청 메서드·URI와 함께 오류로 기록하고 `Exception` 폴백이 가로채지 않는다.
- 응답 조립 보조 메서드 `respond`는 제거하고 각 핸들러가 `ResponseEntity<ErrorResponse>`를 직접 구성한다(`application/json` 고정 유지).
- Bean Validation 의존성이 없어 `MethodArgumentNotValidException` 등 검증 예외는 이 앱에서 도달하지 않는다.

### 진행과 검증

- Java 17 Gradle `build jacocoTestReport`(Checkstyle·PostgreSQL 통합 포함) 40개 테스트 통과, 건너뜀 0. 기존 `GlobalExceptionHandlerTest`는 수정 없이 통과했고 405 `Allow`·415 `Accept`·406·404 `text/html`·5xx 로그 수준과 요청 정보 테스트를 추가했다.
- 격리 Compose(`-p qp42verify`)에서 종목 검색 400, 종목 404, 필수·타입 불일치 파라미터, 405 `Allow`, 읽을 수 없는 본문, 415 `Accept`, 분석 조건 필드 오류, 없는 경로 404, 406, Analytics 중단 502와 복구 후 정상 응답을 실제 HTTP로 확인했다. 스택은 정리했다.
- 미확인: 종목 공급원 503은 Gradle 통합 테스트(`MarketCatalogUnavailableTest`)로만 확인했다.
- 재개 정보: PR 생성·머지 전.
