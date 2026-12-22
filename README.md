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
| 03 추천 및 코스 저장 | 코스 스키마와 화면 틀 | 후보 조회, 코스 조합·검증, 저장 API 및 Vue 연결 |
| 04~06 거래·채팅·운영 | 채팅·알림 스키마와 화면 틀 | 개별·묶음 주문, 모의 결제, 1:1 채팅, 상품별 양도 확인과 운영 처리 |
| 07.02 게시판 | 양도 요청 목록 조회 | 메뉴 노출 범위와 나머지 CRUD는 팀 확인 필요 |

## 추천 작업을 이어받을 때

- 추천 대상은 서비스 DB의 `products`다. `course_items.product_id`는 `products.id`를 참조한다. 마감 전 `ON_SALE` 상태인지 확인한 뒤 기간·인원·예산을 적용하고, 후보와 추천 결과에는 매물 ID를 유지한다.
- 신규 매물은 위치를 나중에 확정할 수 있어 `region`, `region_name`, `latitude`, `longitude`가 비어 있을 수 있다. 좌표가 없는 매물은 이동 시간을 검증한 코스로 표시할 수 없으므로 시연 데이터에는 위치가 있는 매물을 포함한다.
- 팀 제출본에는 조건 입력 폼과 자연어 입력을 같은 추천 흐름으로 연결하는 계획이 있다. 외부 관광 데이터는 주변 장소 보완에 활용하며 판매 매물은 서비스 DB에서 읽는다.
- 거래 연동 시 주문 확보가 먼저 완료되면 탈퇴를 보류하고, 탈퇴가 먼저 완료되면 주문에서 매물 확보를 거절하도록 테스트할 예정이다.

## 시연 배포

Railway 백엔드·MySQL과 Vercel 프론트의 설정·순서는 [배포 안내](deploy/README.md)를 따른다.
실제 Railway 주소를 넣기 전에는 Vercel 배포가 차단된다. 로컬 환경은 기존 방식으로 실행한다.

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

기존 개발 DB를 사용한다면 [판매 완료 매물의 대기 요청 종료 SQL](backend/db/mysql-purchase-close-sold-requests.sql)을
기존 스키마를 선택한 상태에서 실행한다. 이미 판매된 매물에 남은 대기 요청도 종료한다.
같은 DB에 [구매 재요청 SQL](backend/db/mysql-purchase-request-retry.sql)도 실행해 종료 이력과 새 요청을 함께 보관할 수 있도록 한다.

완료된 거래의 문제 신고 기능을 사용하려면 기존 DB에 [문제 신고 테이블 SQL](backend/db/mysql-purchase-issue-reports.sql)과 [신고 처리 사유 추가 SQL](backend/db/mysql-purchase-issue-decisions.sql)을 순서대로 실행한다.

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

클립 등급 기능은 기존 DB에 `backend/db/mysql-purchase-issue-penalties.sql`을 실행한다. 정상 구매·판매 완료마다 각각 1점을 집계하며 전액 환불 건은 제외한다. 등급은 0~2점 새싹 거래자, 3~9점 성장하는 거래자, 10~29점 믿음직한 거래자, 30점 이상 든든한 거래자다. 신고 전액 취소 승인 시 판매자에게 조건 불일치 3점, 예약 확인 불가·이미 사용된 티켓 5점을 자동 감점한다. 기타 사유는 추가 감점이 없다. 운영자는 신고 카드의 감점 기록 확인에서 정정 사유를 남기고 감점을 취소할 수 있다.

### 카카오 로그인

기존 개발 DB에는 `backend/db/mysql-kakao-login.sql`을 실행한다. 새 DB의 `mysql-dev.sql`에는 같은 스키마가 포함되어 있다.
카카오 계정 연결은 `member_oauth_accounts`의 공급자·고유 회원번호로 식별하며 기존 일반 계정과 자동 병합하지 않는다.
카카오 가입자는 이메일·비밀번호 없이 일반 회원으로 생성된다. 닉네임 미제공 시 `카카오 회원`을 기본값으로 사용하며 내 정보에서 변경할 수 있다.

`backend/.env`에 `KAKAO_LOGIN_CLIENT_ID`, `KAKAO_LOGIN_CLIENT_SECRET`, `KAKAO_LOGIN_REDIRECT_URI`를 설정한다.
콜백 기본값은 `http://localhost:8080/login/oauth2/code/kakao`이고 카카오 콘솔에 동일하게 등록해야 한다.
로그인 시작 주소는 `http://localhost:8080/oauth2/authorization/kakao`이다. 성공하면 기존 `/api/me`와 호환되는 세션을 생성한다.
프론트 복귀 주소는 `TRIPIT_FRONTEND_BASE_URL`로 지정하며 기본값은 `http://localhost:5173`이다.
실패하면 `/#/login?kakao=failed`로 돌아간다. 탈퇴 계정은 재생성하거나 로그인시키지 않는다.
현재 단계는 백엔드 계정 연결·세션 생성까지이며, 로그인 버튼 및 카카오 재인증을 이용한 탈퇴는 별도 구현 대상이다.

### 거래 문제 신고 운영자 설정

기존 DB에서는 서비스가 사용하는 스키마를 선택한 뒤 [회원 권한 추가 SQL](backend/db/mysql-member-role.sql)을 실행한다. 앱의 회원가입 화면에서 운영용 계정을 만들고, 다음 SQL의 `operator_login`을 실제 로그인 아이디로 바꿔 실행한다.

```sql
UPDATE members
SET member_role = 'ADMIN'
WHERE login_id = 'operator_login' AND status = 'ACTIVE';

SELECT login_id, status, member_role
FROM members
WHERE member_role = 'ADMIN';
```

조회 결과에 지정한 계정 한 개가 있는지 확인한다. 운영 계정으로 로그인하면 프로필 메뉴에 **거래 문제 관리**가 나타난다. 권한을 회수할 때는 해당 계정의 `member_role`을 `USER`로 되돌린다. 신고 API는 각 요청에서 활성 계정의 DB 권한을 확인한다.

### 3. 시연 계정 확인

| 테스트 아이디 | 비밀번호 | 내 판매 매물 |
| --- | --- | ---: |
| `seller01` | `1234` | 2건 |
| `seller02` | `1234` | 2건 |
| `seller03` | `1234` | 1건 |
| `seller04` | `1234` | 1건 |
| `seller05` | `1234` | 1건 |

홈에서 매물을 확인한 뒤 로그인 → 프로필 → 내 판매 내역 → 매물 상세와 수정 순서로 확인한다. 홈은 최근 5건을 보여주며, 초기 시연 데이터의 전체 판매 가능 매물 7건은 `GET /api/products?size=10`에서 확인할 수 있다.

### 카카오 첫 로그인 닉네임 설정

기존 DB는 업데이트된 앱 실행 전에 `backend/db/mysql-kakao-nickname-setup.sql`을 적용한다.
카카오 계정은 첫 접속 시 닉네임을 직접 저장해야 하며, 기존 카카오 계정도 한 번 설정한다.
설정 완료 여부는 DB에 저장되므로 이후 로그인과 새로고침에서 다시 묻지 않는다.
운영 DB에도 같은 증분 SQL을 적용해야 한다. 외부 DB 접속이 안 되면 최신 코드의 `prod,bootstrap` 프로필로 한 번 배포해 내부망으로 적용한 후 `prod`로 되돌린다.

### 카카오 계정 탈퇴

내 정보 → 회원탈퇴 → 카카오로 본인 확인 → 최종 탈퇴 확인 순서다.
기존 카카오 콜백 URI를 그대로 사용하며 `prompt=login`으로 다시 로그인한다.
현재 계정과 같은 카카오 계정만 인정하고, 서버 세션에 저장한 확인 결과는 5분 후 만료된다.
재인증만으로 탈퇴하지 않으며 최종 POST 요청에 CSRF 토큰과 매물 판매 중지 동의가 필요하다.
진행 중인 거래가 있으면 탈퇴와 카카오 연결 해제를 수행하지 않는다.
연결 해제 실패 시 로컬 DB 변경을 롤백하고 본인 확인을 다시 요청한다. 외부 처리 결과가
불명확한 네트워크 오류 시 재인증하여 재연결한 뒤 다시 시도할 수 있다. 카카오 API와 DB
커밋은 분산 트랜잭션이 아니므로 외부 성공 직후 DB 커밋 실패 시에도 같은 복구가 필요하다.
탈퇴 회원과 거래 기록은 보존한다. 같은 카카오 계정으로 재가입하면 새 회원을 생성하고 카카오 연결만 새 회원으로 옮긴다. 이전 매물·거래·등급은 이전 회원에 남으며, 새 회원은 닉네임 설정부터 다시 시작한다. 거래 이용 제한 계정은 탈퇴 후 재가입으로 제한을 우회할 수 없다.
추가 DB 마이그레이션이나 카카오 관리자 키는 필요 없다. 확인용 토큰은 서버 세션에만
잠시 보관한다. 성공·취소·연결 해제 실패 시 제거하고, 만료된 확인은 사용할 수 없다.
