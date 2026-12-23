# Railway 백엔드 + Vercel 프론트 시연 배포

외부 서비스 생성·결제·배포는 아직 수행하지 않았다. 아래 순서로 계정의 실제 주소와 환경변수를 입력한다.
로컬 `.env`, 관리자 비밀번호 및 카카오·결제 시크릿은 Git에 넣지 않는다.

## 연결 구조

```text
브라우저 → https://고정주소.vercel.app
            ├─ 정적 화면: Vercel
            ├─ /api/* → Railway Spring Boot
            ├─ /oauth2/* → Railway Spring Boot
            └─ /login/oauth2/* → Railway Spring Boot
                                      └─ Railway 내부 MySQL
```

API·카카오 콜백은 브라우저에서 프론트와 같은 출처로 접근한다. 세션 쿠키를 Railway 주소와 Vercel 주소에
나눠 저장하지 않으며, 별도 도메인이나 제3자 쿠키 허용 설정 없이 시연할 수 있도록 준비한 구성이다.
`JSESSIONID`는 HttpOnly·Secure·SameSite=Lax다. HTTPS로 접속해야 한다.
인가 요청과 콜백을 모두 Vercel을 거치게 해야 OAuth state를 보관한 같은 세션을 사용한다.
Railway 주소에서 직접 카카오 로그인을 시작하면 Vercel 콜백에 쿠키가 전달되지 않아 실패한다.

실제 Vercel/Railway에서 프록시의 Set-Cookie 전달, 카카오 왕복, 첨부 업로드는 배포 후 브라우저로 최종 확인한다.
인증·증빙 API에는 CDN 캐시를 사용하지 않는다.

## 1. GitHub에 코드 준비

이 저장소의 변경 내용을 검토해 GitHub 저장소에 반영한다. `.env` 파일은 제외한다.
백엔드 테스트와 프론트 빌드는 로컬에서 먼저 확인한다.

```powershell
cd backend
.\gradlew.bat test bootJar
cd ../frontend
npm ci
npm run build
node --test src/realtime.test.mjs
```

Vercel 배포 시 백엔드 주소가 미설정된 상태라면 의도적으로 빌드가 실패한다. 로컬 빌드는 가능하다.

## 2. Vercel의 고정 프론트 주소 확보

Vercel에서 GitHub 저장소를 연결하고 Root Directory를 `frontend`, Framework를 Vite,
Install Command를 `npm ci`, Build Command를 `npm run build`, Output Directory를 `dist`로 설정한다.
프로젝트의 고정 Production 도메인(`https://프로젝트.vercel.app`)을 확인한다.
첫 배포는 Railway 주소를 설정하기 전이므로 빌드 차단 메시지가 나올 수 있다. 임시 주소로 우회하지 말고 4단계 후 재배포한다.

Vercel 변수는 공개 가능한 지도 JavaScript 키 `VITE_KAKAO_MAP_KEY`만 필요에 따라 입력한다.
`VITE_REALTIME_TRANSPORT=polling`은 선택이며 프로덕션 기본값이 이미 polling이다.
DB 비밀번호·카카오 로그인 시크릿·토스 시크릿은 `VITE_*` 변수에 절대 넣지 않는다.
이 구성은 고정 Production 주소를 기준으로 한다. Preview 주소에서 운영용 API 로그인을 테스트하지 않는다.

## 3. Railway MySQL과 백엔드 생성

1. Railway에 프로젝트를 만들고 MySQL 서비스를 추가한다.
2. 같은 프로젝트에 GitHub 저장소 기반 백엔드 서비스를 추가한다.
3. 백엔드 Root Directory를 `/backend`로 설정한다. `backend/Dockerfile`을 자동 탐지하게 한다.
4. 백엔드 변수에 [railway.variables.example](railway.variables.example)의 값을 입력한다.
   `MySQL` 서비스 이름과 고정 Vercel 주소를 실제 값으로 바꾼다. 카카오 키는 기존 앱의 값을 사용한다.
5. Start Command는 비워 Docker ENTRYPOINT를 사용한다. Railway가 주입하는 `PORT`를 그대로 사용한다.
6. Healthcheck Path는 `/api/health`, Timeout은 `120`초로 설정한다.
7. 백엔드 Networking에서 공개 HTTPS 도메인을 생성한다. 포트는 앱의 `PORT`와 맞춘다.
8. 시연 서버는 한 인스턴스로 운영한다. 시연 중에는 유휴 절전 기능을 사용하지 않는다.

Docker는 Java 17로 실행 JAR을 만들고 비관리자 사용자로 구동한다. `.env`와 로컬 빌드 결과는 이미지에 복사하지 않는다.
운영 프로필은 로컬 설정 파일을 읽지 않고 Railway 변수를 사용한다. DB 스키마를 앱 시작 시 자동 수정하지 않는다.
헬스체크는 DB 연결만 확인하며, 테이블 준비나 전체 기능 정상 동작까지 보증하지 않는다.

MySQL은 백엔드와 같은 프로젝트의 내부 주소로 연결한다. 스키마를 가져올 때만 Railway가 제공하는 TCP Proxy의
외부 Host·Port로 Workbench를 연결한다. 내부 포트와 TCP Proxy 포트가 다를 수 있으니 화면의 실제 값을 사용한다.
DB 이전이 끝나면 시연에 필요 없는 외부 DB 노출은 해제한다.

## 4. Vercel → Railway 경로 설정

실제 Railway 백엔드 HTTPS 도메인을 확보한 뒤 저장소의 `frontend` 폴더에서 실행한다.

```powershell
npm run configure:deploy -- https://실제백엔드.up.railway.app
```

이 명령은 `frontend/vercel.json`의 API·인가 요청·콜백 rewrite 세 개를 변경한다.
주소 뒤에 `/api`를 붙이지 않는다. 결과를 검토해 GitHub에 반영한 뒤 Vercel을 다시 배포한다.
Vercel의 응답 헤더 설정은 인증 API 응답을 저장하지 않도록 한다.

## 5. 빈 DB에 스키마 적용

### 외부 DB 포트에 접속할 수 없는 경우: 내부망에서 초기화

SSAFY·학교 등의 네트워크에서 외부 DB 포트가 차단되면 Workbench나 핫스팟 없이 진행할 수 있다.
Railway **백엔드 서비스**의 `SPRING_PROFILES_ACTIVE` 값을 `prod,bootstrap`으로 바꾸고 배포한다.
앱이 시작되기 전에 내부 MySQL 연결로 누락된 테이블을 생성하고 포함된 증분 SQL을 실행한다. 회원·거래 데이터는 삽입하거나 삭제하지 않는다. 기존 카카오 계정 테이블에 `nickname_configured` 컬럼이 없으면 추가한다.
재시작해도 `CREATE TABLE IF NOT EXISTS`를 사용하므로 중복 생성되지 않는다.

Online 확인 후 `SPRING_PROFILES_ACTIVE`를 `prod`로 되돌리고 다시 배포한다.
현재 포함된 증분 SQL은 `mysql-kakao-nickname-setup.sql`과 `mysql-course-alert-hidden.sql`이다. 다른 기존 스키마 차이는 자동으로 수정하지 않는다.
이 방식을 사용했다면 아래 SQL 파일을 별도로 실행할 필요가 없고, 외부 DB 공개 접속도 필요하지 않다.

초기화 리소스는 `backend/src/main/resources/db/railway-schema.sql`이다.
기준 스키마를 변경한 뒤에는 저장소 루트에서 `node deploy/generate-bootstrap-schema.mjs`를 실행해 함께 갱신한다.

### Workbench로 직접 적용하는 경우

배포용 스키마는 [mysql-schema.sql](mysql-schema.sql)이다. 현재 로컬 개발 DB의 구조만 내보낸 스냅샷이며,
회원·거래 데이터와 자격증명은 포함하지 않는다. 카카오 계정 연결 테이블을 포함해 31개 테이블이 있다.

Workbench에서 Railway MySQL에 연결해 Railway의 DB(기본 이름은 화면에서 확인)를 기본 스키마로 선택하고,
이 파일을 열어 전체 실행한다. `USE tripit`이나 `CREATE DATABASE`가 없으므로 선택한 DB에 생성된다.
**테이블이 없는 새 DB에서만 실행한다.** 기존 DB의 갱신·마이그레이션 용도가 아니다.

기존의 `mysql-dev.sql`과 여러 증분 SQL을 이 파일에 추가로 중복 실행하지 않는다.
샘플 계정·로컬 회원을 자동 복사하지 않는다. 배포 후 회원가입하거나 승인한 시연 데이터만 별도로 이전한다.
운영자 계정은 일반 회원가입 후 해당 로그인 아이디의 `members.member_role`을 `ADMIN`으로 지정한다.

이후 로컬 스키마가 바뀌면 이 스냅샷도 다시 생성·검증해야 한다. 기존 운영 DB에는 별도 증분 SQL을 사용한다.

## 기존 데이터를 시연 데이터로 교체: `prod,showcase-reset`

이번에 확인한 시연 데이터로 Railway DB를 교체할 때 사용하는 별도 프로필이다. **백엔드가 연결한 DB의 기존 회원·카카오 연결·상품·거래·채팅·알림 등 앱 데이터 31개 테이블을 비운다.** 필요한 데이터는 먼저 백업한다. MySQL 서비스나 DB 볼륨을 삭제할 필요는 없다.

1. 이번 변경을 GitHub에 반영한다. Railway에 이 코드와 SQL 리소스가 포함된 버전이 배포되어야 한다.
2. Railway **백엔드 서비스 → Variables**에서 다음 값을 설정하고 재배포한다. 기존 DB 접속 변수는 그대로 사용한다.

   ```properties
   SPRING_PROFILES_ACTIVE=prod,showcase-reset
   ```

3. 로그에서 `SHOWCASE_RESET_COMPLETE`를 확인한다. 누락된 테이블 생성·기존 앱 데이터 삭제·시연 데이터 삽입을 내부망으로 수행한다. `bootstrap`을 함께 붙일 필요는 없다.
4. `SPRING_PROFILES_ACTIVE=prod`로 되돌리고 다시 배포한다.
5. `ssafy1 / 12341234`(김싸피), `ssafy2 / 12341234`(이싸피), `admin / 1111`로 로그인해 확인한다. 재배포 전 로그인 세션은 다시 로그인한다.

결과는 회원 13명, 판매 중 상품 200건, 판매 완료 상품·거래·양도 정보 각 62건, 채팅방 3개·메시지 12개다. 두 시연 계정은 각각 서로 다른 7명과 완료 거래가 있다. 상세 구성은 [시연 구성안](showcase-plan.md)을 참고한다.

삭제와 데이터 삽입, 완료 기록 저장은 하나의 트랜잭션이다. 데이터 삽입이나 건수 검증에 실패하면 데이터 삭제도 롤백하고 앱 시작을 중단한다. 테이블 생성·알려진 스키마 갱신은 그 전에 별도로 수행된다. 앱 외의 테이블이나 InnoDB가 아닌 테이블이 있으면 데이터 삭제를 거부한다.

성공 기록은 같은 DB의 `tripit_showcase_installations`에 저장한다. 프로필을 실수로 남겨 두거나 서버가 재시작해도 `SHOWCASE_RESET_ALREADY_APPLIED`를 남기고 데이터를 유지한다. 이 프로필은 반복 초기화 버튼이 아니다. 완료 기록을 지우지 않는다.

적용 SQL은 `backend/src/main/resources/db/railway-showcase-seed.sql`, 삭제 허용 테이블은 `railway-showcase-tables.txt`다. 원본 `backend/db/mysql-showcase-seed.sql` 또는 스키마를 바꾼 뒤 `node deploy/generate-showcase-resources.mjs`로 함께 갱신한다. 전체 시드 생성 명령 `node scripts/build-showcase-seed.mjs`도 리소스를 갱신한다. 이용 일정은 DB에 최초 삽입하는 날짜 기준으로 생성된다.

## 6. 카카오·지도·결제 주소 설정

카카오 디벨로퍼스의 기존 앱 → 플랫폼 키 → 로그인에 사용하는 REST API 키에 다음 URI를 추가한다.

```text
https://고정주소.vercel.app/login/oauth2/code/kakao
```

Railway 변수 `KAKAO_LOGIN_REDIRECT_URI`도 위와 완전히 같게 지정한다.
`TRIPIT_FRONTEND_BASE_URL`은 `https://고정주소.vercel.app`이며 마지막 `/`와 `/#/`를 붙이지 않는다.
로컬 URI는 삭제하지 않아도 된다. 새 카카오 앱을 만들면 기존 카카오 회원 식별자가 달라지므로 같은 앱을 유지한다.
카카오 지도는 사용하는 JavaScript 키의 허용 도메인에도 프론트 주소를 추가한다.
결제 시연은 토스 테스트 키만 사용한다. SDK의 실제 결제 가능 여부는 배포 도메인에서 테스트한다.

## 7. 시연 전 검증

- 프론트 `/api/health`가 `{"status":"UP"}`인지 확인한다.
- 비로그인 `/api/me`는 401, 로그인 이후 같은 주소는 회원 정보를 반환해야 한다.
- 카카오 버튼 → 동의 → 프론트 복귀 후 새로고침해도 로그인이 유지되는지 확인한다.
- 로그아웃 후 보호된 API에 접근할 수 없어야 한다.
- 구매자·판매자 브라우저를 분리해 채팅·알림·거래 상태를 확인한다.
- 증빙 이미지와 전자 티켓 업로드·조회 및 토스 테스트 결제·취소를 확인한다.
- 환경변수·키·비밀번호가 빌드 결과나 공개 저장소에 포함되지 않았는지 확인한다.

배포 빌드는 채팅·알림을 보이는 탭에서 3초 간격으로 조회한다. 백그라운드 탭은 멈추고 복귀 시 갱신한다.
로컬 개발은 기존 WebSocket을 사용한다. 시연에서는 메시지·읽음 표시·알림에 최대 몇 초의 지연이 있다.
서버 세션은 메모리에 있으므로 백엔드 재시작·재배포 시 다시 로그인해야 한다.
이미지·전자 티켓의 DB 저장분은 MySQL 볼륨에 유지되지만 Railway 컨테이너 파일시스템에 저장한 파일은 영구 저장소로 간주하지 않는다.
카카오 가입자의 비밀번호 변경 및 재인증 기반 탈퇴는 별도 구현 대상이다.

## 비용과 종료

Railway의 백엔드·MySQL·볼륨 사용량 및 요금은 대시보드에서 확인한다. 시연 전 예산 알림을 설정한다.
시연 종료 후 데이터를 백업하고 필요 없는 서비스를 정리한다. DB 볼륨 삭제는 데이터 삭제이므로 별도로 판단한다.

## 공식 참고 자료

- [Railway Dockerfile](https://docs.railway.com/builds/dockerfiles)
- [Railway 헬스체크](https://docs.railway.com/deployments/healthchecks)
- [Railway MySQL](https://docs.railway.com/databases/mysql)
- [Vercel 외부 rewrite](https://vercel.com/docs/routing/rewrites)
- [카카오 Redirect URI](https://developers.kakao.com/docs/ko/app-setting/app#redirect-uri)
