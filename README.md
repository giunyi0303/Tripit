# Trip:It | 여행 예약 양도 서비스

트립잇은 쓰지 못한 여행 예약을 매물로 등록하고 다른 여행객에게 양도하는 서비스다. 판매자가 올린 숙박권·체험권 등을 탐색하고, 날짜·인원·예산에 맞는 매물을 여행 코스로 조합하는 것이 팀의 목표다.

- **프론트엔드** Vue 3 · Vite
- **백엔드** Java 17 · Spring Boot · Spring Security 세션 · MyBatis
- **데이터베이스** MySQL

## 현재 진행 상황


| WBS | 확인한 구현 | 남은 작업 |
| --- | --- | --- |
| 02.01 회원·인증 | 가입, 로그인·로그아웃, 새로고침 시 세션 확인, 내 정보 조회, 닉네임·비밀번호 변경, 탈퇴 | 이메일 비밀번호 재설정은 후순위로 보류 |
| 02.02·02.03 판매 매물 | 로그인한 회원을 판매자로 연결해 등록, 내 판매 내역 조회, 탈퇴 시 판매 중인 매물 판매 중지 | 예약 증빙 첨부, 개별 매물 수정·판매 중지 |
| 02.04·02.05 탐색 | 공개 매물 목록 API, 본인 매물 상세 API와 화면 | 공개 매물 상세, 지도, 날짜·가격 필터 |
| 03 추천 및 코스 저장 | 팀 기획에 날짜·인원·예산 기반 조합과 자연어 입력이 포함됨 | 후보 조회, 코스 조합·검증, 저장 API 및 화면 |
| 04~06 거래·채팅·운영 | 탈퇴와 새 매물 등록은 같은 회원 행을 잠가 처리 | 개별·묶음 주문, 모의 결제, 1:1 채팅, 상품별 양도 확인과 운영 처리 |
| 07.02 게시판 | 양도 요청 목록 조회 | 메뉴 노출 범위와 나머지 CRUD는 팀 확인 필요 |

## 추천 작업을 이어받을 때

- 추천 대상은 서비스 DB의 `listings`다. 마감 전 `ON_SALE` 상태인지 확인한 뒤 기간·인원·예산을 적용하고, 후보와 추천 결과에는 매물 ID를 유지한다.
- 신규 매물은 위치를 나중에 확정할 수 있어 `region`, `region_name`, `latitude`, `longitude`가 비어 있을 수 있다. 좌표가 없는 매물은 이동 시간을 검증한 코스로 표시할 수 없으므로 시연 데이터에는 위치가 있는 매물을 포함한다.
- 팀 제출본에는 조건 입력 폼과 자연어 입력을 같은 추천 흐름으로 연결하는 계획이 있다. 외부 관광 데이터는 주변 장소 보완에 활용하며 판매 매물은 서비스 DB에서 읽는다.
- 거래 연동 시 주문 확보가 먼저 완료되면 탈퇴를 보류하고, 탈퇴가 먼저 완료되면 주문에서 매물 확보를 거절하도록 테스트할 예정이다.

## 로컬 실행

IntelliJ에서는 프로젝트 루트를 열고 `backend/build.gradle`을 Gradle 프로젝트로 연결한다. 터미널에서는 아래 순서로 실행한다.

1. MySQL에서 [개발용 매물 SQL](backend/db/mysql-dev.sql)을 실행한다. 새 DB에서 회원·내 판매 내역을 테스트하려면 아래 회원 스키마와 판매자 관계도 한 번 적용한다. 이미 해당 테이블이나 열이 있는 DB에서는 필요한 변경만 적용한다.

   ```sql
   USE tripit;

   CREATE TABLE IF NOT EXISTS members (
       id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
       login_id VARCHAR(50) NOT NULL UNIQUE,
       password_hash VARCHAR(255) NOT NULL,
       email VARCHAR(254) NOT NULL UNIQUE,
       nickname VARCHAR(50) NOT NULL,
       status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
       created_at DATETIME(6) NOT NULL
   );

   ALTER TABLE listings
       ADD COLUMN seller_id BIGINT NULL,
       ADD CONSTRAINT fk_listings_seller
           FOREIGN KEY (seller_id) REFERENCES members(id);
   ```

2. `backend/.env`에 로컬 MySQL 접속 값을 입력한다. 이 파일은 Git에서 제외된다.

   ```properties
   TRIPIT_DB_USERNAME=your_mysql_username
   TRIPIT_DB_PASSWORD=your_mysql_password
   # TRIPIT_DB_URL=jdbc:mysql://127.0.0.1:3306/tripit
   ```

3. 백엔드와 프론트엔드를 각각 실행한다.

   ```sh
   cd backend
   ./gradlew bootRun
   ```

   ```sh
   cd frontend
   npm ci
   npm run dev
   ```

   Vue의 Vite 개발 서버는 `/api`를 Spring 서버의 기본 포트 `8080`으로 전달한다.

4. 가입 → 로그인 → 판매하기 → 마이페이지 → 내 판매 내역 → 상품명 클릭 순서로 확인한다. 개발용 매물 SQL의 샘플은 판매자가 연결되지 않아 개인 판매 내역에는 표시되지 않는다. 로컬 테스트 계정은 저장소에 포함되지 않는다.

