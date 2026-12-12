# Trip:It 개발 프로젝트

Vue 프론트엔드와 Spring Boot 백엔드를 같은 저장소에서 관리한다. 두 앱의 빌드와 실행은 각각의 폴더에서 진행한다.

| 폴더·문서 | 역할 |
| --- | --- |
| `frontend/` | Vue 화면과 브라우저 코드 |
| `backend/` | Java 17 및 Spring Boot 서버 |
| [01_API명세서.md](01_API명세서.md) | 1차 구현을 위한 프론트·백엔드 API 계약 |

## 로컬 실행

IntelliJ에서 이 파일이 있는 프로젝트 루트를 연다. 백엔드 Gradle 프로젝트는 `backend/build.gradle`이다.

별도 터미널 두 개에서 실행한다.

**프론트엔드**

```sh
cd frontend
npm ci
npm run dev
```

터미널에 표시된 Vite 주소를 브라우저에서 연다.

**백엔드**

```sh
cd backend
./gradlew bootRun
```

Spring 서버는 기본적으로 8080 포트에서 실행한다. 현재 단계에는 API 경로와 데이터베이스 연결이 없다.
