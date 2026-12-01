# QuantPilot 개발 지침

## 기술 및 개발 원칙

- Spring Boot 백엔드는 Gradle의 Groovy DSL로 빌드하고, 애플리케이션 설정은 YAML로 작성한다.
- React 프론트엔드의 표준 언어는 TypeScript다. 기존 JSX의 TypeScript 전환은 별도 작업으로 진행할 수 있다.
- 사용자 기능 단위의 수직적 개발을 우선한다. 기능의 완료에 필요한 명세, Python 분석, Spring Boot API, React 화면 변경을 같은 작업과 PR에 묶는다. 해당 기능에 필요한 구성 요소를 실제로 연결하고 화면에 표시되는 분석 결과나 오류 안내까지 검증한다. 로컬 서비스 실행 방법은 [README](README.md#서비스-초기-환경-실행)를 참고한다.
- 독립적인 기술 개선, 인프라 구축, 연구·실험은 별도 작업으로 진행할 수 있다. 분석 연구의 재현 방법과 테스트는 [Analytics 안내](analytics/README.md)를 참고한다.
