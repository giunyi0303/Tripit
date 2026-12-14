# Trip:It | 여행 예약 양도 서비스

트립잇은 쓰지 못한 여행 예약을 매물로 등록하고 다른 여행객에게 양도하는 서비스다. 판매자가 올린 숙박권·체험권 등을 탐색하고, 날짜·인원·예산에 맞는 매물을 여행 코스로 조합하는 것이 팀의 목표다.

- **프론트엔드** Vue 3 · Vite
- **백엔드** Java 17 · Spring Boot · Spring Security 세션 · MyBatis
- **데이터베이스** MySQL

## 현재 진행 상황


| WBS | 확인한 구현 | 남은 작업 |
| --- | --- | --- |
| 02.01 회원·인증 | 가입, 로그인·로그아웃, 새로고침 시 세션 확인, 내 정보 조회, 닉네임·비밀번호 변경, 탈퇴 | 이메일 비밀번호 재설정은 후순위로 보류 |
| 02.02·02.03 판매 매물 | 로그인한 회원을 판매자로 연결해 등록, 내 판매 내역 조회·상세·수정, 탈퇴 시 판매 중인 매물 판매 중지 | 예약 증빙 첨부, 개별 매물 판매 중지 |
| 02.04·02.05 탐색 | 공개 매물 목록 API, 본인 매물 상세 API와 화면 | 공개 매물 상세, 지도, 날짜·가격 필터 |
| 03 추천 및 코스 저장 | 문장·조건 입력, 매물 후보 조회, 코스 조합(최대 3개), 추천 이유, Vue 연결 | 코스 저장 API와 화면, 외부 API 키 적용 후 실제 응답 확인 |
| 04~06 거래·채팅·운영 | 채팅·알림 스키마와 화면 틀 | 개별·묶음 주문, 모의 결제, 1:1 채팅, 상품별 양도 확인과 운영 처리 |
| 07.02 게시판 | 양도 요청 목록 조회 | 메뉴 노출 범위와 나머지 CRUD는 팀 확인 필요 |

## 추천 작업을 이어받을 때

- 추천 대상은 서비스 DB의 `products`다. `course_items.product_id`는 `products.id`를 참조한다. 마감 전 `ON_SALE` 상태인지 확인한 뒤 기간·인원·예산을 적용하고, 후보와 추천 결과에는 매물 ID를 유지한다.
- 신규 매물은 위치를 나중에 확정할 수 있어 `region`, `region_name`, `latitude`, `longitude`가 비어 있을 수 있다. 좌표가 없는 매물은 이동 시간을 검증한 코스로 표시할 수 없으므로 시연 데이터에는 위치가 있는 매물을 포함한다.
- 팀 제출본에는 조건 입력 폼과 자연어 입력을 같은 추천 흐름으로 연결하는 계획이 있다. 외부 관광 데이터는 주변 장소 보완에 활용하며 판매 매물은 서비스 DB에서 읽는다.
- 추천 코드는 `course`(조합·조회), `ai`(문장 변환·추천 이유), `external`(카카오모빌리티·TourAPI), `region`·`condition`(지역·조건)에 있다. 점수 가중치와 제한값은 `application.properties`의 `tripit.course.*`에서 바꾼다.
- 키가 없으면 LLM은 mock, 이동시간은 직선거리 추정으로 동작하고 주변 장소는 채우지 않는다. 실제 호출은 `backend/.env`에 `LLM_*`, `KAKAO_REST_API_KEY`, `TOUR_API_KEY`를 넣어 켠다.
- 지역 코드는 `data/regions.json`과 `products.region`이 같은 값을 쓴다. 지역을 추가하면 `frontend/src/courseOptions.js`도 함께 바꾼다.
- 매물 상태·가격을 바꾸는 코드는 같은 트랜잭션에서 `ProductStatusChangedEvent`를 발행해 추천 캐시를 지운다. 새 매물은 최대 10분 뒤 같은 조건의 추천에 반영된다.
- 거래 연동 시 주문 확보가 먼저 완료되면 탈퇴를 보류하고, 탈퇴가 먼저 완료되면 주문에서 매물 확보를 거절하도록 테스트할 예정이다.

## 로컬 실행

Java 17, MySQL 8, Node.js 20.19 이상 또는 22.12 이상이 필요하다. IntelliJ에서 프로젝트 루트를 열고 `backend/build.gradle`을 Gradle 프로젝트로 연결한다.

### 1. MySQL 초기화

새 DB는 저장소 루트에서 아래 세 파일을 순서대로 실행한다. `root` 대신 본인의 MySQL 계정을 사용할 수 있다. MySQL Workbench에서도 같은 순서로 실행할 수 있다.

```sh
mysql -u root -p --default-character-set=utf8mb4 < backend/db/mysql-dev.sql
mysql -u root -p --default-character-set=utf8mb4 < backend/db/mysql-planned-features.sql
mysql -u root -p --default-character-set=utf8mb4 < backend/db/mysql-demo-seed.sql
```

- [기본 스키마](backend/db/mysql-dev.sql)는 회원·상품·게시글 테이블을 만든다. DB에 `listings`가 이미 있다면 Spring을 종료하고 [이전 SQL](backend/db/mysql-rename-listings-to-products.sql)을 먼저 실행한다. 두 매물 테이블이 모두 있다면 DB 상태를 먼저 확인한다.
- [통합 스키마](backend/db/mysql-planned-features.sql)는 코스·AI 로그·평가·채팅·알림 테이블을 만든다. [전체 ERD](backend/db/ERD.md)에서 관계와 필드를 볼 수 있다.
- [시연 데이터 SQL](backend/db/mysql-demo-seed.sql)은 로컬 개발 전용이다. 처음 실행할 때를 기준으로 이용 날짜와 판매 마감을 채운다. 다시 실행해도 기존 계정과 같은 판매자·제목의 매물을 덮어쓰지 않는다. 이전 테스트로 계정 상태나 날짜가 바뀌었다면 빈 개발 DB에서 시연을 준비한다.

### 2. 백엔드와 프론트 실행

저장소 루트에서 `cp backend/.env.example backend/.env`를 실행하고 `backend/.env`에 본인의 MySQL 접속 정보를 넣는다. `backend/.env`는 Git에서 제외된다.

IntelliJ에서는 **TripIt MySQL**을 실행한다. 터미널에서는 아래 명령을 사용한다.

```sh
cd backend
./gradlew bootRun
```

별도 터미널을 저장소 루트에서 열고 다음을 실행한다.

```sh
cd frontend
npm ci
npm run dev
```

Vite가 표시한 주소(기본 `http://localhost:5173`)로 접속한다. Vue의 `/api` 요청은 Spring의 `8080` 포트로 전달된다.

### 3. 시연 계정 확인

| 테스트 아이디 | 비밀번호 | 내 판매 매물 |
| --- | --- | ---: |
| `seller01` | `1234` | 2건 |
| `seller02` | `1234` | 2건 |
| `seller03` | `1234` | 1건 |
| `seller04` | `1234` | 1건 |
| `seller05` | `1234` | 1건 |

홈에서 매물을 확인한 뒤 로그인 → 프로필 → 내 판매 내역 → 매물 상세와 수정 순서로 확인한다. 홈은 최근 5건을 보여주며, 초기 시연 데이터의 전체 판매 가능 매물 7건은 `GET /api/products?size=10`에서 확인할 수 있다.
