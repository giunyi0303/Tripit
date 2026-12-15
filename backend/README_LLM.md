# Trip:It LLM · 코스 추천

여행 조건을 문장이나 폼으로 받아, 판매 중인 매물을 조합한 코스를 최대 3개 추천하는 기능을 정리한 문서다. 서비스 소개와 실행 방법은 [전체 README](../README.md), 테이블은 [ERD](db/ERD.md)에서 관리한다.

- [처음 실행할 때](#처음-실행할-때)
- [현재 상태](#현재-상태)
- [전체 흐름](#전체-흐름)
- [API](#api)
- [LLM 사용 원칙](#llm-사용-원칙)
- [키 설정](#키-설정)
- [시연용 매물](#시연용-매물)
- [문장 → 조건 변환](#문장--조건-변환)
- [코스 조합](#코스-조합)
- [추천 이유 생성](#추천-이유-생성)
- [코스 저장](#코스-저장)
- [코스 알림](#코스-알림)
- [실패 시 동작](#실패-시-동작)
- [캐시](#캐시)
- [호출 기록](#호출-기록)
- [측정 결과](#측정-결과)
- [코드 위치](#코드-위치)
- [추가한 라이브러리](#추가한-라이브러리)
- [기존 파일에서 바꾼 부분](#기존-파일에서-바꾼-부분)
- [테스트](#테스트)
- [다른 기능과 맞출 점](#다른-기능과-맞출-점)
- [남은 작업](#남은-작업)

## 처음 실행할 때

[전체 README](../README.md)의 순서(`mysql-dev.sql`, `mysql-planned-features.sql`, `mysql-demo-seed.sql`)대로 DB를 만든 뒤 아래를 더 한다. 프론트엔드와 백엔드에 새 패키지를 추가하지 않았으므로 원래대로 `npm install`과 Gradle 빌드만 하면 된다.

1. 코스 알림 테이블: `mysql -u root -p --default-character-set=utf8mb4 < backend/db/mysql-course-alerts.sql` ([코스 알림](#코스-알림))
2. 시연용 매물(선택): `backend/db/mysql-course-seed.sql`, `backend/db/mysql-demo-photos.sql` ([시연용 매물](#시연용-매물))
3. 키(선택): `backend/.env`에 GMS·카카오·TourAPI 키와 `TRIPIT_DEV_IDS`, `frontend/.env.local`에 `VITE_KAKAO_MAP_KEY` ([키 설정](#키-설정)). `.env.example` 그대로(`LLM_PROVIDER=mock`)면 키 없이 뜨고 LLM 대신 모의 응답을 쓴다. 키가 없으면 이동시간은 직선거리로 추정하고, 주변 장소는 비우고, 지도 자리에는 안내 문구가 나온다. `LLM_PROVIDER=openai`로 바꾸면 GMS 키가 꼭 있어야 한다.

## 현재 상태

| 기능 | 상태 |
| --- | --- |
| 문장 → 조건 변환 | 구현, GMS 실제 호출 확인 |
| 이어서 말해 조건 고치기 | 구현, GMS 실제 호출 확인 |
| 매물 조합 코스 추천 | 구현, MySQL 확인 |
| 추천 이유 생성 | 구현, GMS 실제 호출 확인 |
| 이동시간 (카카오모빌리티) | 구현, 실제 호출 확인 |
| 주변 관광지·음식점 (TourAPI) | 구현, 실제 호출 확인 |
| 코스 저장·목록·상세·삭제 | 구현, MySQL 확인 |
| 코스 알림 (조건에 맞는 매물이 올라오면 알림) | 구현, MySQL 확인. LLM을 부르지 않음 |
| Vue 화면 (`#/courses`, `#/courses/saved`, `#/courses/alerts`, 헤더 종 아이콘) | 연결 |

## 전체 흐름

```text
문장 입력 ── POST /api/courses/parse
              LLM → 스키마 검증 → 업무 규칙 검증
                ├ 검증에 걸림 → 걸린 이유를 알려 주고 한 번 다시 요청
                └ 그래도 실패 → 규칙 파서
    ↓ 조건 확인·수정 (이어서 말하거나 폼에 직접 입력)
추천 요청 ── POST /api/courses/recommend
              매물 후보 조회 → 조합·점수 계산 → (없으면 조건 완화)
              → 이동시간 검증 → 주변 장소 채우기
    ↓ 코스 최대 3개를 먼저 표시
추천 이유 ── POST /api/courses/reasons
              코스마다 LLM 병렬 호출 → 사실 대조 ─ 실패 → 템플릿 문장
    ↓ 마음에 드는 코스 선택
코스 저장 ── POST /api/courses
              보관 중인 추천 결과를 DB에 저장
```

추천 API를 셋으로 나눈 이유는 LLM이 느리거나 실패해도 폼 입력만으로 추천까지 갈 수 있고, 코스를 먼저 보여준 뒤 이유를 채울 수 있기 때문이다.

## API

문장 변환(`parse`), 추천(`recommend`), 매물 바꾸기(`replace`), 추천 이유(`reasons`)는 로그인하지 않아도 쓸 수 있다. 코스 저장, 저장한 코스 조회와 삭제, 코스 알림과 알림 조회는 로그인이 필요하고, 하지 않으면 `401`이다. 비회원 요청도 CSRF 토큰은 필요하다. 오류는 `{ "code": "...", "message": "...", "fieldErrors": [] }` 형식이며 입력 오류는 `400 INVALID_REQUEST`다.

| 메서드와 경로 | 요청 본문 | 성공 응답 |
| --- | --- | --- |
| `POST /api/courses/parse` | `sentence` (500자 이하), `previousConditions` (선택) | `200`, `conditions`, `missingFields`, `nights`, `fallback`, `promptVersion` |
| `POST /api/courses/recommend` | 아래 조건 | `200`, `requestId`, `courses`, `fallback`, `relaxed`, `nextAction` |
| `POST /api/courses/reasons` | `requestId` | `200`, `requestId`, `promptVersion`, `reasons` (`rank`, `text`, `reasonSource`) |
| `POST /api/courses` | `requestId`, `rank` | `201`, `id` |
| `GET /api/courses/me` | 없음 | `200`, 코스 배열 (`id`, `title`, `startDate`, `endDate`, `people`, `totalPrice`, `itemCount`, `changedItemCount`, `savedAt`) |
| `GET /api/courses/{id}` | 없음 | `200`, 코스 정보와 `reason`, `items`, `fillers` |
| `DELETE /api/courses/{id}` | 없음 | `204` |
| `POST /api/courses/replace` | `requestId`, `rank`, `productId`, `excludedProductIds` (선택) | `200`, 바뀐 `course`, `reason` |
| `POST /api/course-alerts` | `recommend`와 같은 조건 | `201`, `id`, `summary` |
| `GET /api/course-alerts` | 없음 | `200`, 알림 배열 (`id`, `summary`, `conditions`, `expiresOn`, `active`, `createdAt`, `hitCount`, `lastHitAt`) |
| `GET /api/course-alerts/{id}` | 없음 | `200`, 알림 하나 |
| `DELETE /api/course-alerts/{id}` | 없음 | `204` |
| `GET /api/notifications` | 없음 | `200`, `unreadCount`, `items` 최근 20개 (`id`, `type`, `title`, `body`, `productId`, `link`, `createdAt`, `read`) |
| `POST /api/notifications/{id}/read`, `POST /api/notifications/read-all` | 없음 | `204` |
| `GET /api/locations` | `query` (쿼리 문자열) | `200`, 장소 최대 5개 (`name`, `address`, `region`, `regionName`, `latitude`, `longitude`) |

`recommend`의 요청 본문은 다음과 같다. 모든 값이 선택이고 정하지 않은 값은 `null`로 둔다. `previousConditions`도 `nights`를 뺀 같은 형식이다.

```json
{
  "startDate": "2026-12-22",
  "endDate": "2026-12-23",
  "nights": null,
  "people": 2,
  "budget": 300000,
  "region": "GANGNEUNG",
  "productTypes": ["STAY", "EXPERIENCE"],
  "preferences": ["바다"],
  "flexibleDays": 0
}
```

- 정하지 않은 조건은 빼고 찾는다. `region`이 없으면 모든 지역, 인원이 없으면 인원 제한 없이, 예산이 없으면 금액 제한 없이, `productTypes`가 비어 있으면 모든 유형에서 찾는다.
- 날짜가 둘 다 없으면 오늘부터 60일 안의 매물로, 매물이 시작하는 날마다 출발해 보고 점수가 높은 코스를 고른다. 길이는 `nights`(0~14박)이고, 비우면 1박 2일부터 3박 4일까지 코스가 나올 때까지 늘린다. 숙박을 뺀 유형만 골랐으면 당일부터 찾는다.
- 날짜를 하나만 주면 `nights`(없으면 1박, 숙박을 뺐으면 당일)로 나머지 날짜를 정한다. `flexibleDays`는 0~7이고 날짜가 있을 때만 쓴다. 여행은 14박까지, 날짜는 3년 뒤까지 받는다.
- **아무 조건도 없으면** 매물이 있는 지역 중 3곳을 무작위로 골라 지역과 출발일마다 점수 상위 코스를 모은 뒤, 그중 20개를 무작위로 뽑아 3개를 고른다. 매번 다른 결과가 나오도록 캐시하지 않고, 추천 이유도 LLM 없이 템플릿으로 쓴다.
- 후보는 `ON_SALE`이고 마감 전이며 지역과 좌표가 있는 매물이다. 코스는 최대 3개이고 코스 하나는 한 지역 안에서 만든다.
- 각 코스에는 `rank`, `startDate`, `endDate`, `region`, `items`, `fillers`, `totalPrice`, `totalOriginPrice`, `score`, `travelEstimated`가 들어간다. 매물(`items`)에는 이용 가능 인원 `capacity`가 있어 화면에 코스를 쓸 수 있는 최대 인원을 보여준다. `items`와 `fillers`는 `dayNo`별로 `seq` 순번을 나눠 쓴다. 코스의 시각은 한국 시간이며 시차 표기가 없다.
- 조건에 맞는 코스가 없으면 날짜 ±1일, 가까운 지역, 예산 +10% 순으로 넓히고 적용한 항목을 `relaxed`에 담는다. 그래도 없으면 `courses`가 비고 `nextAction`은 `WRITE_WANTED_POST`다.
- 추천 결과는 1시간 보관한다. 지난 `requestId`로 이유를 요청하거나 저장하면 `404 RECOMMEND_RESULT_NOT_FOUND`다.
- `replace`는 바꿀 매물이 없으면 `404 REPLACEMENT_NOT_FOUND`, 코스의 매물이 팔렸거나 수정됐으면 `404 COURSE_CHANGED`다.
- 저장한 코스가 없거나 다른 회원의 코스면 조회와 삭제 모두 `404 COURSE_NOT_FOUND`다.

## LLM 사용 원칙

- LLM은 **문장을 조건으로 바꾸는 일**과 **추천 이유를 쓰는 일**만 한다.
- 매물 선택, 가격 계산, 일정 배치는 서버의 규칙으로 처리한다. LLM이 매물을 고르지 않으므로 없는 매물이 코스에 들어갈 수 없다.
- LLM 응답은 그대로 믿지 않고 검증한 뒤 사용한다.

## 키 설정

`backend/.env`에 넣는다. 이 파일은 Git에서 제외된다. 키를 `.env.example`이나 `application.properties`에 적지 않는다.

```properties
LLM_PROVIDER=openai
LLM_BASE_URL=https://gms.ssafy.io/gmsapi/api.openai.com/v1
LLM_API_KEY=
LLM_MODEL=gpt-4.1-mini
KAKAO_REST_API_KEY=
TOUR_API_KEY=
```

| 항목 | 설명 |
| --- | --- |
| `LLM_PROVIDER` | `openai`는 실제 호출, `mock`은 키 없이 규칙으로 만든 모의 응답. `mock`이면 키가 있어도 호출하지 않는다 |
| `LLM_BASE_URL` | `/v1`까지 적는다. `/chat/completions`는 코드가 붙인다 |
| `KAKAO_REST_API_KEY` | 비우면 이동시간을 직선거리로 추정한다 |
| `TOUR_API_KEY` | 공공데이터포털 일반 인증키. Encoding 키와 Decoding 키 모두 된다. 비우면 주변 장소를 채우지 않는다 |
| `TRIPIT_DEV_IDS` | LLM 지표 대시보드를 볼 수 있는 로그인 아이디. 쉼표로 여러 개. 비우면 아무도 볼 수 없다 |

코스 지도는 카카오 지도 **JavaScript 키**가 필요하다. REST 키와 같은 카카오 앱의 키이고, `frontend/.env.local`에 넣는다(git에 올리지 않는다).

```properties
VITE_KAKAO_MAP_KEY=
```

카카오 개발자 사이트의 앱 설정에서 JavaScript SDK 도메인에 `http://localhost:5173`을 등록해야 지도가 뜬다. 등록하지 않으면 `domain mismatched` 오류가 난다. 키가 없거나 지도를 불러오지 못하면 지도 자리에 안내 문구만 나오고 나머지 화면은 그대로 동작한다.

`LLM_PROVIDER=openai`일 때 주소, 키, 모델 중 하나라도 비어 있으면 서버가 시작되지 않는다. 시작 로그의 `LLM provider=... model=...`에서 적용된 값을 확인할 수 있다.

## 시연용 매물

기본 시연 매물은 7건뿐이라 코스가 잘 만들어지지 않는다. 추천을 시연하거나 품질을 측정할 때 [코스용 매물 SQL](db/mysql-course-seed.sql)을 저장소 루트에서 추가로 실행한다.

```sh
mysql -u root -p --default-character-set=utf8mb4 < backend/db/mysql-course-seed.sql
```

- 강릉·부산·제주에 72건씩 216건을 넣는다. 이용 시작일은 실행일 3일 뒤부터 20일 뒤까지다.
- 장소 이름과 가격은 지어낸 값이다. 판매자는 `course01`~`course03`(비밀번호 `1234`)이다.
- 매물마다 사진(`thumbnail_url`)을 넣는다. 한국관광공사 TourAPI에서 매물 근처의 관광지(해변, 공원, 거리 등)를 찾아 고른 사진이다(공공누리 제1유형). 매물 자체의 사진이 아니고, 실제 업체로 오해하지 않도록 숙소·음식점·체험 업체 사진은 쓰지 않았다. 화면에는 "사진: 한국관광공사 · 근처 장소"라고 출처를 표시한다.
- 기본 시연 매물 7건에도 같은 방식으로 사진을 넣으려면 [`mysql-demo-photos.sql`](db/mysql-demo-photos.sql)을 실행한다. 팀원의 `mysql-demo-seed.sql`은 바꾸지 않았다.
- 다시 실행하면 판매가 모두 끝난 매물만 새로 넣는다. 홈 화면에는 기존 시연 매물이 먼저 보인다.

지우려면 아래 SQL을 실행한다. 채팅이나 저장한 코스에서 쓰인 매물이 있으면 외래 키 때문에 실패하므로 그 기록을 먼저 지운다.

```sql
DELETE p FROM products p JOIN members m ON m.id = p.seller_id WHERE m.login_id IN ('course01', 'course02', 'course03');
```

## 문장 → 조건 변환

`ConditionParseService`가 다음 순서로 처리한다.

1. 같은 날 같은 문장의 결과가 캐시에 있으면 바로 반환한다.
2. 기준일, 지역 목록, 선호 태그, JSON 스키마를 프롬프트에 넣어 LLM을 호출한다.
3. JSON 스키마로 형식을 검증한다.
4. 과거 날짜, 3년보다 먼 날짜, 14박 초과, 인원 범위, 없는 지역 코드 같은 업무 규칙을 검증한다.
5. 3, 4번에 걸리면 걸린 이유(`endDate가 startDate보다 앞섬`)와 이전 답을 보내 한 번만 다시 요청한다.
6. 그래도 실패하거나, 시간이 1.5초도 남지 않았거나, 호출 자체가 실패하면 규칙 파서(`RuleConditionParser`)를 쓰고 `fallback=true`로 알린다.

`15명이서`처럼 사용자가 말한 값이 허용 범위를 벗어난 경우, 다시 요청할 때 다른 값을 지어내지 않고 비우게 한다. 비운 값은 그 조건 없이 추천한다.

규칙 파서는 `20일`처럼 월 없이 쓴 날짜를 다음으로 돌아오는 날로 읽는다. 확신할 수 없는 표현은 비워 두고 사용자가 입력하게 한다.

비어 있는 값(`missingFields`)은 LLM 응답 대신 서버가 다시 계산한다. 조건 JSON에는 박 수가 없어서, 날짜 없이 `2박 3일`만 말하면 규칙 파서로 읽어 `nights`로 돌려준다.

| 설정 | 값 |
| --- | --- |
| 프롬프트 | `prompts/parse_v2.txt` (`tripit.ai.parse.prompt-version`) |
| 응답 스키마 | `schema/parse-output.schema.json` |
| 다시 요청 프롬프트 | `prompts/parse_retry_v1.txt` (`tripit.ai.parse.retry-prompt-version`) |
| 응답 제한 시간 | 다시 요청까지 합쳐 6초 (`tripit.ai.parse.timeout`) |
| 다시 요청할 최소 시간 | 1.5초 (`tripit.ai.parse.retry-min-time`). 제한 시간보다 길게 두면 다시 요청하지 않는다 |
| 규칙 파서와 합치는 방식 | `rule-first` (`tripit.ai.parse.strategy`) |
| 연결 제한 시간 | 3초 (`tripit.llm.openai.connect-timeout`, 추천 이유에도 적용) |

응답 제한은 처음에 3초였지만 GMS를 거친 실제 호출이 1.5~4.1초 걸려 6초로 늘렸다. 연결 제한은 1초일 때 서버 시작 후 첫 호출이 실패한 적이 있어 3초로 늘렸고, 이후 서버를 4번 새로 켜서 8회 호출한 결과 모두 성공했다(2026-12-14).

### 규칙 파서와 합치는 방식

`tripit.ai.parse.strategy`로 바꾼다. 비교 결과는 [측정 결과](#규칙-파서와-합치는-방식-비교)에 있다.

| 값 | 동작 |
| --- | --- |
| `full-fallback` | LLM이 실패하면 규칙 파서 결과를 통째로 쓴다 |
| `field-merge` | 검증에 걸린 필드만 규칙 파서 값으로 바꾸고 나머지는 LLM 값을 쓴다. 시작일과 종료일은 함께 바꾼다. 답을 받지 못했으면 통째로 쓴다 |
| `rule-first` (기본) | 규칙 파서가 확실하게 읽은 문장은 LLM을 부르지 않는다. 그 밖에는 `full-fallback`과 같다 |

`rule-first`는 필수 값과 지역이 모두 있고, 인원과 금액이 하나씩만 나오고, `말고`·`빼고`·`정도`·`출발`·`1인 20만 원`처럼 앞뒤를 함께 읽어야 하는 말이 없을 때만 확실하다고 본다(`RuleCertainty`).

### 이어서 말해 조건 고치기

`previousConditions`를 함께 보내면 이번 문장에서 말한 조건만 바꾼다.

```json
{
  "sentence": "예산은 40만으로 하고 하루 더 있을래",
  "previousConditions": { "startDate": "2026-12-26", "endDate": "2026-12-27", "people": 2, "budget": 300000, "region": "GANGNEUNG" }
}
```

- LLM은 **바꿀 필드만** 출력하고 서버가 이전 조건에 덮어쓴다. 전체를 다시 쓰게 하면 말하지 않은 값이 달라질 수 있기 때문이다. 프롬프트는 `prompts/parse_edit_v1.txt`, 응답 스키마는 `schema/parse-edit-output.schema.json`이다.
- `하루 더`, `한 명 늘었어`, `10만 원 더`처럼 이전 값이 필요한 말도 계산한다. 시작일만 바꾸면 박 수를 유지한다.
- `날짜 다시 정할래`처럼 새 값이 없으면 비워서 다시 묻는다. `처음부터 다시`라고 하면 이전 조건을 버린다.
- 검증과 다시 요청은 새 문장과 같다. LLM이 실패하면 `RuleConditionEditor`가 같은 방식으로 고친다. `rule-first`여도 고치는 말은 LLM에 맡긴다.
- 이전 조건은 화면에서 온 값이라 허용 범위를 벗어난 값과 모르는 태그를 지우고 쓴다.

화면은 폼에 값이 하나라도 있으면 그 값을 `previousConditions`로 보낸다. 손으로 고친 값도 유지되고, `조건 비우기`를 누르면 새로 시작한다.

## 코스 조합

### 후보 조회

`products`에서 `ON_SALE`, 판매 마감 전, 지역과 좌표가 있는 매물 중 기간·인원·예산에 맞는 것을 할인율 순으로 지역당 30개까지 읽는다. 지역이 "어디든"이면 후보가 많은 지역 3곳을 찾는다. 코스 하나는 한 지역 안에서만 만든다.

추천받는 회원이 올린 매물은 뺀다.

DB의 UTC 시각은 조회할 때 한국 시간으로 바꿔 계산한다.

### 조합 규칙

- 총액은 예산을 넘지 않고, 매물의 이용 시간은 겹치지 않는다.
- 같은 밤에는 숙박을 하나만 넣고, 체험·이용권은 하루 2개까지 넣는다.
- 숙소에 체크인한 뒤에도 밤 10시(`tripit.course.evening-end`)까지는 체험을 넣는다. 체크인 시각부터 30분은 비워 둔다.
- 같은 날 이동 거리는 직선거리 합계 60km까지 허용한다.
- 최종 후보는 카카오모빌리티 이동시간으로 다시 확인하고, 시간이 맞지 않는 코스는 다음 후보로 바꾼다.

### 코스 추천 화면

- 문장을 입력하면 조건을 채우고 바로 추천한다. 찾은 조건은 아래 선택 칸에 표시되어 고칠 수 있다.
- 지역, 날짜(언제든 또는 날짜 고르기), 기간, 인원, 예산은 모두 골라도 되고 비워도 된다. 상품 유형과 취향은 접어 둔다.
- 아무것도 고르지 않으면 버튼이 `아무거나 추천받기`, 결과를 본 뒤에는 `다른 코스 보기`가 된다.
- 추천 코스는 한 번에 하나씩 보여준다. 위의 `‹ ›` 화살표나 `추천 1·2·3` 탭으로 넘기고, 휴대폰에서는 카드를 옆으로 밀어도 넘어간다(지도 위에서는 넘기지 않는다).
- `N개 비교하기`를 누르면 코스를 나란히 놓고 날짜, 총액, 할인액, 숙박, 체험·이용권 수, 들러 볼 곳, 하루 평균 이동시간, 최대 인원을 비교한다. 가장 나은 값은 초록색으로 표시한다. `이 코스 보기`로 그 코스로 돌아간다.
- 다른 코스보다 나은 점은 배지로 붙인다(`할인 최고`, `가장 저렴`, `일정 꽉 참`, `이동 적음`). 모두 같은 값이면 붙이지 않는다. 응답에 이미 있는 가격·매물·이동시간으로 화면에서 계산하므로 서버 변경이나 LLM 호출은 없다.
- 코스마다 카카오 지도에 일정 순서대로 번호 마커를 찍고 일차별 색의 선으로 잇는다. 양도 매물은 색을 채운 번호, 들러 볼 곳(주변 장소)은 테두리만 있는 번호다. 일정에도 같은 번호를 붙인다. 좌표는 응답의 `items[].lat/lng`, `fillers[].lat/lng`이고, 저장한 코스 상세도 같다. 매물을 바꾸면 지도도 다시 그린다.
- 코스마다 매물 사진을 위에 크게 보여주고, 일정의 매물 옆에도 작은 사진을 붙인다(`items[].thumbnailUrl`). 기간, 유형별 매물 수, 최대 인원을 칩으로 요약한다.
- 코스를 찾는 동안에는 자리 표시 카드를, 추천받기 전에는 사용 방법 3단계를 보여준다. 넓은 화면에서는 조건 칸이 따라 내려온다.
- 로그인하지 않아도 추천받고 매물을 바꿀 수 있다. 이때는 `저장한 코스` 탭과 `코스 저장` 버튼을 보여주지 않는다.
- 문장에서 찾지 못한 지역, 날짜, 인원, 예산은 점선으로 강조하고 "몇 명이서 가세요?"처럼 짧게 묻는다. 고르면 질문이 사라진다. 비워 둔 채 추천받아도 된다.
- 추천 이유는 코스를 먼저 보여준 뒤 채운다. 이유 요청이 실패하면 화면에서 같은 모양의 기본 문장을 만들어 보여주고, 추천 결과가 만료돼 `404`가 오면 `다시 추천받기` 버튼을 보여준다.
- 인원 없이 추천받아 저장한 코스는 `people`과 `budget`을 0으로 저장하고 목록에서 인원을 표시하지 않는다.

### 매물 하나만 바꾸기

추천 화면의 `바꾸기`는 나머지 매물을 그대로 두고 하나만 바꾼다. 숙박은 같은 밤, 체험·이용권은 같은 날에 쓸 수 있는 매물 중 점수가 가장 높은 것을 고른다. 이미 보여준 매물은 다시 나오지 않는다. 추천 이유는 LLM을 다시 부르지 않고 템플릿으로 바꾼다.

### 점수

| 항목 | 가중치 | 의미 |
| --- | ---: | --- |
| 할인율 | 0.30 | 원가 대비 절약한 비율 |
| 밤 커버율 | 0.20 | 숙박으로 채운 밤의 비율 |
| 낮 일정 커버율 | 0.20 | 체험·이용권이 있는 날의 비율 |
| 구성 적정도 | 0.15 | 매물 수가 3개에 가까울수록 높음 |
| 선호 일치 | 0.10 | 선호 태그와 제목이 맞는 매물의 비율 |
| 예산 여유 | 0.05 | 남은 예산의 비율 |
| 이동 부담 | -0.20 | 하루 평균 이동시간 |
| 다양성 감점 | -0.30 | 먼저 고른 코스와 겹치는 매물의 비율 |

가중치와 제한값은 `application.properties`의 `tripit.course.*`에서 바꾼다.

### 조건 완화

코스가 없으면 날짜 ±1일, 가까운 지역, 예산 +10% 순으로 조건을 누적해 넓힌다. 사용자가 정하지 않은 조건은 넓히지 않는다. 적용한 단계는 응답의 `relaxed`에 담기고 화면에도 표시된다.

### 이동시간 표시

`ScheduleTravel`이 일정에 보이는 순서대로 바로 앞 장소에서 걸리는 자동차 시간을 구한다. 추천 응답과 저장한 코스 상세가 같은 방식을 쓴다.

| 구간 | 계산 | 화면 표시 |
| --- | --- | --- |
| 매물 → 매물 | 카카오모빌리티 | 차로 29분 |
| 주변 장소가 낀 구간 | 직선거리 추정 | 차로 약 10분 (추정) |
| 그날 첫 장소 | 전날 밤 숙소에서 출발 | 숙소에서 차로 13분 |
| 전날 숙박이 없는 날의 첫 장소 | 출발지를 알 수 없음 | 표시 안 함 |

응답의 `travelMinutesFromPrev`가 분, `travelMinutesEstimated`가 추정 여부다. 주변 장소까지 경로 API로 구하면 호출이 크게 늘어 추정값을 쓴다.

### 주변 장소

매물 사이에 2시간 이상 비면 반경 5km 안의 관광지·음식점을 하루 3곳까지 채운다. 결제 대상이 아니므로 `fillers`에 따로 담는다. TourAPI가 관광지로 주는 화장실·주차장·안내소·휴게소는 뺀다. 오늘 출발하면 이미 지난 시간은 채우지 않는다.

이동시간 검증과 주변 장소는 각각 2초까지 기다린다(`tripit.course.verify.deadline`, `tripit.course.filler.deadline`). 처음에 1초였지만 서버 시작 후 첫 호출이 시간을 넘긴 적이 있어 늘렸다. 이후 서버를 4번 새로 켜서 확인한 첫 추천은 0.9~1.1초였고 실패는 없었다(2026-12-14).

## 추천 이유 생성

`ReasonService`가 코스마다 LLM을 병렬로 호출한다. 할인액과 할인율은 서버가 계산해 넘기고, LLM에는 해당 코스의 데이터만 준다. 프롬프트는 `prompts/reason_v2.txt`, 제한 시간은 5초다.

사용자의 선호는 코스에 실제로 있는 것만 넘기고, 예산은 넘기지 않는다. 처음에 모두 넘겼더니 온천이 없는 코스를 온천 코스라고 쓰거나 할인율을 예산과 비교하는 문장이 나왔다([측정 결과](#추천-이유)).

`ReasonFactChecker`가 문장 속 값을 코스 데이터와 대조한다.

| 대조 항목 | 통과 기준 |
| --- | --- |
| 금액 | 총액·원가·할인액·예산·매물 가격 중 하나와 일치. `8만 원`처럼 반올림한 값도 허용 |
| 할인율 | 코스나 매물의 할인율, 예산 사용률과 1%p 이내. `예산 대비 40% 할인`은 불일치 |
| 날짜·기간·인원 | 코스 조건과 일치 |
| 「」 안의 이름 | 코스에 있는 매물이나 장소 |
| 지역명 | 코스 지역과 일치 |
| 형식 | 2문장, 200자 이내 |

맞지 않으면 코스 데이터로 만든 템플릿 문장(`ReasonTemplate`)으로 바꾼다. 응답의 `reasonSource`로 `LLM`과 `TEMPLATE`을 구분한다.

숫자와 이름만 대조하므로 "전망이 아름답다" 같은 주관적인 표현은 걸러내지 못한다.

## 코스 저장

`SavedCourseService`가 추천받은 코스를 `courses`, `course_items`, `course_fillers`에 저장한다.

- 화면은 `requestId`와 `rank`만 보낸다. 가격과 일정은 서버가 보관한 추천 결과에서 읽으므로 화면에서 값을 바꿔 저장할 수 없다.
- 추천 이유는 화면에 보여준 문장을 저장한다. 아직 만들지 않았으면 템플릿 문장을 저장한다.
- 매물은 저장할 때의 가격(`price_snapshot`)과 버전(`product_version`)을 남기고, 조회할 때 현재 매물과 비교한다.

| `availability` | 의미 | 화면 표시 |
| --- | --- | --- |
| `ON_SALE` | 저장할 때와 같은 내용으로 판매 중 | 매물 상세로 연결 |
| `CHANGED` | 판매 중이지만 저장한 뒤 수정됨 | 현재 가격 또는 수정 안내 |
| `ENDED` | 판매 중지·완료 또는 마감 | 판매 종료 |

매물의 제목과 이용 시각은 현재 값을 보여준다. 주변 장소를 들르는 시각은 테이블에 없어 저장하지 않고 순서만 유지한다. 코스를 삭제하면 일정도 함께 지워지고 매물은 그대로다.

## 코스 알림

맞는 코스가 없을 때(또는 조건을 넓혀서만 나왔을 때) "이 조건으로 코스가 생기면 알림 받기"를 누르면 조건을 저장해 두고, 매물이 새로 올라오면 거꾸로 그 매물로 코스가 완성되는 조건을 찾아 알린다. LLM은 부르지 않고 추천과 같은 조합 엔진만 쓴다.

1. 팀원의 `ProductService.createProduct`가 매물을 넣은 뒤 `ProductRegisteredEvent`를 낸다.
2. `CourseAlertService`가 트랜잭션이 커밋된 뒤 별도 스레드 하나(`courseAlertExecutor`)에서 받는다. 매물 등록 응답은 기다리지 않고, 확인이 실패해도 등록에는 영향이 없다.
3. 아직 확인하지 않은 판매 중 매물마다, 같은 지역이거나 지역을 정하지 않은 알림 중 기간이 남은 것만 고른다. 판매자 본인의 알림은 뺀다.
4. 알림마다 `CourseRecommendService.completesCourse`로 저장한 조건 그대로(넓히지 않고) 그 지역을 탐색해, 새 매물이 들어간 코스가 이동시간 검증까지 통과하는지 본다.
5. 완성되면 `notifications`에 `COURSE_ALERT` 알림을 넣고 `course_alert_hits`에 남긴다. 같은 알림과 매물로는 한 번만 보낸다.

- 헤더 종 아이콘이 30초마다(탭을 보고 있을 때만) 안 읽은 수를 확인한다. 알림을 누르면 읽음 처리하고 `#/courses?alert=번호`로 가서 그 조건을 채워 바로 다시 찾는다.
- 회원 한 명이 기다리는 알림은 10개까지다. 같은 조건을 다시 누르면 새로 만들지 않는다. 날짜를 정한 알림은 도착일(날짜 조정을 했으면 그만큼 뒤)이 지나면, 날짜가 없으면 30일 뒤에 끝난다.
- 서버가 뜰 때 가장 큰 매물 번호부터 확인을 시작하므로, 서버가 꺼져 있던 동안 올라온 매물로는 알리지 않는다.
- 매물 하나를 확인한 시간과 맞춰 본 알림 수는 `course_alert_runs`에 남는다. LLM 지표 대시보드의 "코스 알림"에서 조건 하나를 확인하는 평균 시간과 알림을 눌러 본 비율을 볼 수 있다(`GET /api/dev/course-alert-stats?days=7`). 구매 기능이 없어 구매 전환 대신 열어 본 비율을 쓴다.

테이블은 [`mysql-course-alerts.sql`](db/mysql-course-alerts.sql)로 만든다. 팀원의 `mysql-planned-features.sql`에 있는 `notifications` 테이블을 쓰므로 그 파일을 먼저 실행해야 한다.

```sh
mysql -u root -p --default-character-set=utf8mb4 < backend/db/mysql-course-alerts.sql
```

## 실패 시 동작

| 상황 | 동작 |
| --- | --- |
| 문장 변환 답이 검증에 걸림 | 한 번 다시 요청, 그래도 실패하면 규칙 파서 결과 사용 |
| 문장 변환 LLM 실패·시간 초과·읽을 수 없는 응답 | 규칙 파서 결과 사용 |
| 추천 이유 LLM 실패·사실 불일치 | 템플릿 문장 사용 |
| 카카오모빌리티 실패 | 직선거리로 추정 (`travelEstimated=true`) |
| TourAPI 실패 | 해당 코스의 주변 장소를 비움 |
| 조건에 맞는 매물 없음 | 조건 완화 후에도 없으면 빈 목록 반환 |

LLM이 실패해도 화면은 계속 동작하므로, 실제 호출 여부는 화면이 아니라 [호출 기록](#호출-기록)으로 확인한다.

## 캐시

서버 메모리(Caffeine)를 사용하며 서버를 다시 시작하면 사라진다.

| 대상 | 유지 시간 |
| --- | --- |
| 문장 변환 결과 (검증을 통과한 LLM 결과만) | 24시간 |
| 같은 조건의 추천 결과 | 10분 |
| `requestId`별 추천 결과와 추천 이유 | 1시간 |
| 이동시간, 주변 장소 | 24시간 |

같은 조건의 추천 결과를 꺼낼 때 매물이 모두 판매 중이고 `products.version`이 그대로인지 DB에서 확인한다. 하나라도 바뀌었으면 다시 추천한다. 새 매물은 최대 10분 뒤 같은 조건의 추천에 반영된다. 판매 중인 매물이 있는 회원은 자기 매물을 빼야 하므로 추천 결과를 따로 캐시한다.

## 호출 기록

LLM 호출은 `ai_call_logs`에 남는다. 문장 변환은 호출마다, 추천 이유는 코스마다 한 행이다. 테이블은 바꾸지 않았다. `member_id`가 필수 컬럼이라 비회원 호출은 DB 대신 서버 로그에 `비회원 AI 호출 requestId=... tokens=...`로 남긴다.

```sql
SELECT call_type, model, input_tokens, output_tokens, latency_ms, success, validation_error
FROM ai_call_logs
ORDER BY id DESC
LIMIT 10;
```

- `success=1`이면 LLM 결과를 그대로 사용한 것이다. 실패 원인은 `validation_error`에 남는다.
- `model`이 `mock`이면 모의 응답, `cache`면 캐시 적중, `unknown`이면 응답을 받지 못한 호출, `rule`이면 `rule-first`가 LLM을 부르지 않은 문장이다.
- 다시 요청한 문장은 같은 `request_id`로 두 행이 남는다. 첫 행은 `success=0`, `fallback=0`이고, 둘째 행의 `prompt_version`은 `parse_v2+parse_retry_v1`이다. 두 행의 `latency_ms`를 더하면 사용자가 기다린 시간이다.

다시 요청해서 살린 수(`rescued`), 규칙 파서로 넘어간 수(`fallback`), 늘어난 시간은 이렇게 센다.

```sql
SELECT COUNT(DISTINCT request_id) AS requests,
       SUM(model = 'rule') AS rule_only,
       SUM(success = 0 AND fallback = 0) AS retried,
       SUM(prompt_version LIKE '%+parse_retry%' AND success = 1) AS rescued,
       SUM(fallback) AS fallback,
       ROUND(AVG(CASE WHEN prompt_version LIKE '%+parse_retry%' THEN latency_ms END)) AS retry_extra_ms
FROM ai_call_logs
WHERE call_type = 'PARSE' AND model <> 'cache';
```

`gpt-4.1-mini` 실제 호출 기준(2026-12-14)이다. 횟수가 적어 참고용으로만 본다.

| 종류 | 입력 토큰 | 출력 토큰 | 응답 시간 |
| --- | ---: | ---: | ---: |
| 문장 변환 | 약 2,550 | 50~80 | 1.5~4.1초 |
| 추천 이유 (코스당) | 570~620 | 50~80 | 1.7~3.4초 |

### LLM 지표 대시보드

발표·시연용 개발자 화면이다. 고객이 쓰는 메뉴에는 없고 `#/dev/llm` 주소로 들어간다. `.env`의 `TRIPIT_DEV_IDS`에 적은 아이디로 로그인해야 하고, 다른 회원은 `403`, 비로그인은 `401`이다. `ai_call_logs`만 읽고 LLM은 부르지 않는다.

`GET /api/dev/llm-stats?days=7&includeMock=false` (`days`는 0~365, 0이면 전체. 모의 LLM 기록은 기본으로 뺀다)

| 지표 | 계산 |
| --- | --- |
| 폴백률 | 규칙 파서나 기본 문장으로 대신한 호출 / 전체 호출 |
| 할루시네이션 차단 | 추천 이유 검증에서 `FACT_MISMATCH`로 막은 수 / 추천 이유 LLM 호출 |
| 평균·95% 응답시간 | 실제로 LLM을 부른 호출만. 캐시와 규칙 파서는 뺀다 |
| 캐시 적중률 | 캐시 적중(`model=cache`) / (캐시 적중 + LLM 호출) |
| LLM 답 통과율 | 검증을 통과한 LLM 답 / LLM 호출 |

프롬프트 버전별 통과율·폴백률·응답시간·토큰, 날짜별 호출과 폴백, 실패 원인(`validation_error` 앞부분)도 보여준다. 차트는 라이브러리 없이 CSS로 그린다. 집계는 자바에서 해 MySQL과 테스트용 H2에서 같게 동작한다.

## 측정 결과

2026-12-14에 GMS `gpt-4.1-mini`와 시연용 매물 223건으로 쟀다.

> 평가 문장 52개는 실제 사용자에게 받은 것이 아니다. 노션 예시 2개, 직접 쓴 13개, 개발하면서 지어낸 37개다. 아래에서 새로 쓴 100문장(합치는 방식 40, 허용 범위 20, 이어서 고치기 40)도 모두 지어낸 것이다. 정답은 실행하기 전에 정했지만 실제 사용자 문장에서는 수치가 달라질 수 있다.

```sh
cd backend
./gradlew bootRun --args='--spring.profiles.active=mysql,eval'
```

[시연용 매물](#시연용-매물)을 먼저 넣어야 한다. **실제 LLM을 700번 정도 호출하므로** 필요할 때만 실행한다. 25분쯤 걸린다. `quality`는 LLM을 쓰지 않는다. 결과는 `build/eval`에 텍스트로 남고, 문장 변환 결과는 `eval_cases`와 `eval_results`에도 쌓인다. 일부만 재려면 `--tripit.eval.targets=quality`처럼 `parse`, `edit`(이어서 고치기), `retry`(다시 요청, 합치는 방식), `quality`, `flow` 중에서 고른다.

### 문장 변환 정확도

| 항목 | 규칙 파서 | `parse_v1` | `parse_v2` (사용 중) |
| --- | ---: | ---: | ---: |
| 필드 정확도 | 83.4% → 94.2% | 93.8% | **96.4%** |
| 8개 필드 모두 일치 | 40.4% → 69.2% | 71.2% | **80.8%** |
| 선호 태그 | 100.0% | 84.6% | 96.2% |
| 평균 응답 시간 | 1ms | 2.6초 | 2.0초 |
| 평균 토큰 | 0 | 2,021 | 2,618 |

- 규칙 파서의 뒤쪽 값은 이 측정을 보고 월 없는 날짜, `내일모레` 등을 읽게 고친 뒤의 값이다. 같은 문장으로 다시 쟀으므로 실제보다 높을 수 있다. 선호 태그 정답은 규칙 파서의 키워드와 같은 기준이라 규칙 파서에 유리하다.
- `parse_v2`가 자주 틀린 것은 `다음 주 토요일`의 날짜 계산, `1박당 20만 원`에 인원까지 곱하는 경우, 월 없이 쓴 `20일`이다.

### 검증에 걸린 답 다시 요청하기

같은 호출에서 첫 답만 썼을 때와 다시 요청했을 때를 비교했다.

| 문장 | 검증에 걸림 | 규칙 파서로 넘어간 비율 | 평균 응답 (다시 요청한 문장) |
| --- | ---: | ---: | ---: |
| 평소 문장 92개 | 0건 | 0% → 0% | – |
| 허용 범위를 벗어난 문장 20개 × 3회 | 25건 | **41.7% → 1.7%** | 1.9초 → 3.8초 |
| 첫 답을 일부러 망가뜨린 52개 | 52건 | 100% → 0% | 1.9초 → 3.7초 |

- **평소 문장에서는 검증에 걸린 적이 없어 효과도 없다.** `어제부터`, `20박`, `0원`처럼 범위를 벗어난 말에서 효과가 난다. 실제 사용자가 이런 말을 얼마나 하는지는 [호출 기록](#호출-기록)으로 확인해야 한다.
- 범위를 벗어난 문장에서 살린 24건은 모두 정답과 같았다. 규칙 파서로 넘어갔다면 12건만 맞았다. 같은 문장을 3번씩 실행한 것이라 서로 다른 문장은 10개가 안 된다.
- 앞서 두 번 더 쟀을 때는 46.7% → 0%, 43.3% → 0%였다.

### 규칙 파서와 합치는 방식 비교

같은 LLM 답을 두고 합치는 방식만 바꿔 비교했다. 왼쪽 문장은 `rule-first`의 판단 기준을 확정한 뒤에 쓴 40개다.

| 방식 | 모두 일치 (새 문장) | LLM 호출 | 평균 응답 | 모두 일치 (기존 52문장) | LLM 호출 |
| --- | ---: | ---: | ---: | ---: | ---: |
| `full-fallback` | 82.5% | 40회 | 1.79초 | 76.9% | 52회 |
| `field-merge` | 82.5% | 40회 | 1.79초 | 76.9% | 52회 |
| `rule-first` | **95.0%** | **18회 (-55%)** | **0.82초** | **82.7%** | **39회 (-25%)** |

- `rule-first`는 LLM이 자주 틀리는 요일과 `1박당` 계산을 규칙 파서가 맡아 정확도도 올랐다. 새 문장을 처음 쟀을 때는 80.0% → 92.5%였고, 그 뒤 범위를 벗어난 문장에서 찾은 규칙 파서 버그를 고쳤다.
- 줄어드는 호출 수는 문장이 얼마나 정돈됐는지에 달렸다. 말투가 자유로운 기존 문장에서는 25%만 줄었다.
- `field-merge`는 다시 요청하기를 켜면 쓰일 일이 거의 없어 `full-fallback`과 같다. 다시 요청하지 않을 때는 망가뜨린 52문장에서 69.2% → 76.9%로 나았다. 응답 시간을 늘리지 않으려면 다시 요청하는 대신 쓸 수 있다.

### 이어서 고치기

이전 조건과 후속 문장 40쌍으로 쟀다.

| 방식 | 필드 정확도 | 모두 일치 | 평균 응답 |
| --- | ---: | ---: | ---: |
| 이전 조건을 모르고 해석 (`parse_v2`) | 34.7% | 2.5% | 2.1초 |
| `parse_edit_v1` (사용 중) | **99.4%** | **95.0%** | 1.2초 |
| 규칙 (`RuleConditionEditor`) | 98.8% → 100% | 92.5% → 100% | 1ms 미만 |

- `parse_edit_v1`이 틀린 2개는 `처음부터 다시`에서 이전 선호를 지우지 않은 것과 `1박당 30만 원`에 인원까지 곱한 것이다.
- 규칙의 뒤쪽 값은 이 문장에서 틀린 것을 보고 고친 값이라 실력으로 볼 수 없다. LLM이 실패했을 때의 대체로만 쓴다.

### LLM 실패 30%

정답 조건으로 추천하면 코스가 나오는 35문장으로 문장 입력부터 추천까지 이어서 실행했다. LLM 호출의 30%를 시간 초과, 오류, 깨진 JSON으로 바꿨다.

| 항목 | 처음 | 규칙 파서 수정 후 | 다시 요청 추가 후 |
| --- | ---: | ---: | ---: |
| 문장 변환 LLM 실패 | 10건 | 8건 | 10건 |
| 추천까지 성공 | 28건 (80.0%) | 31건 (88.6%) | **31건 (88.6%)** |
| 대체가 없을 때의 성공 | 24건 | 27건 | 25건 |
| 조건까지 모두 맞음 | – | 27건 | 29건 |

실패하는 호출은 실행할 때마다 조금씩 달라 수치도 몇 건씩 바뀐다. 추천하지 못한 경우는 규칙 파서가 일부 조건을 찾지 못한 것이고, 화면에서는 빠진 값을 직접 입력해 계속할 수 있다. 시간 초과와 HTTP 오류는 다시 요청하지 않으므로 이 실험에서는 다시 요청하기의 효과가 작다. 실패를 넣지 않으면 35건 중 34~35건이 추천까지 갔다.

### 추천 이유

| 항목 | `reason_v1` | `reason_v2` (사용 중) |
| --- | ---: | ---: |
| 만든 문장 | 93개 | 96개 |
| 사실 대조에서 걸러 템플릿으로 바꿈 | 2개 (2.2%) | 2개 (2.1%) |
| 대조를 통과했지만 코스에 없는 온천·야경·카페를 말함 | 9개 | **0개** |
| 대조를 통과했지만 할인율을 예산과 비교함 | 8개 | **0개** |

아래 두 줄은 통과한 문장에서 해당 표현을 찾아 센 것이다. 그 밖의 과장된 표현까지 모두 확인한 것은 아니다.

### 추천 품질

무작위 조건 100개로 조합 엔진의 1등 코스와 싼 매물부터 담은 코스를 비교했다. 저녁 일정을 허용한 뒤인 2026-12-15에 쟀고 LLM은 쓰지 않는다. 두 방법 모두 95개에서 코스를 만들었고 아래는 그 평균이다.

| 항목 | 조합 엔진 | 싼 순서 |
| --- | ---: | ---: |
| 할인액 | **87,032원** | 66,811원 |
| 할인율 | 38.3% | 37.4% |
| 숙박으로 채운 밤 | **73.4%** | 24.7% |
| 체험·이용권이 있는 날 | 76.5% | **86.8%** |
| 매물 수 | 2.55개 | 3.12개 |
| 하루 이동시간 (추정) | 10.9분 | 14.8분 |
| 결제 금액 | 140,821원 | 111,716원 |

조합 엔진은 할인액이 30% 크고 숙박을 훨씬 많이 채우지만, 일정이 있는 날은 싼 순서보다 적다. 가격과 할인율을 지어낸 매물이라 실제 서비스의 할인액으로 볼 수는 없다.

## 코드 위치

`backend/src/main/java/com/tripit` 아래에 있다.

| 패키지 | 역할 |
| --- | --- |
| `ai/llm` | LLM 호출, 모의 응답, 장애 주입 |
| `ai/parse` | 문장 → 조건 변환과 고치기, 검증, 규칙 파서, 합치는 방식 |
| `ai/reason` | 추천 이유 생성, 사실 대조, 템플릿 |
| `ai/prompt`, `ai/log` | 프롬프트 읽기, 호출 기록 |
| `course` | 추천 API, 후보 조회, 조건 완화 |
| `course/engine` | 조합 탐색, 점수, 다양성 선택 |
| `course/travel`, `course/filler`, `course/cache` | 이동시간 검증, 주변 장소, 추천 캐시 |
| `external` | 카카오모빌리티, 카카오 로컬(장소 검색), TourAPI 호출 |
| `course/saved` | 코스 저장·조회·삭제 |
| `course/alert`, `notification` | 코스 알림, 헤더 알림 조회와 읽음 처리 |
| `eval` | 변환 정확도, 추천 품질, LLM 실패 상황 측정. `eval` 프로필로 실행할 때만 동작 |
| `region`, `condition` | 지역 목록, 여행 조건, 선호 태그 |
| `common/cache`, `common/config` | 캐시 구현과 설정, `tripit.*` 설정값 등록, 호출 기록용 비동기 스레드, 기준 시각(한국 시간) |
| `common/error` | 코스 API 전용 오류 응답. 회원·매물 API에는 적용되지 않는다 |

프롬프트·스키마·지역 데이터는 `src/main/resources`의 `prompts`, `schema`, `data`에 있고, SQL은 `mappers`의 `CourseProductMapper.xml`(후보 조회), `SavedCourseMapper.xml`(코스 저장), `AiCallLogMapper.xml`(호출 기록), `EvalMapper.xml`(측정 결과), `CourseAlertMapper.xml`·`NotificationMapper.xml`(코스 알림)에 있다. 평가 문장은 `eval`에 한 줄에 하나씩 있다. `parse_cases.jsonl`은 새 문장, `strategy_cases.jsonl`은 합치는 방식 비교, `retry_cases.jsonl`은 허용 범위를 벗어난 문장, `edit_cases.jsonl`은 이전 조건과 후속 문장이다. 화면은 `frontend/src`의 `CourseRecommend.vue`, `SavedCourses.vue`, `CourseAlerts.vue`, `NotificationPanel.vue`, `CourseRecommend.css`, `courseOptions.js`다.

프롬프트를 고칠 때는 기존 파일을 덮어쓰지 않고 `parse_v3.txt`처럼 새 버전을 만든 뒤 `prompt-version`을 바꾼다. 버전이 호출 기록에 남아 결과를 비교할 수 있다.

## 추가한 라이브러리

Java, Spring Boot, MyBatis, Vue 버전과 기존 DB 테이블 구조는 바꾸지 않았고 프론트엔드 패키지도 추가하지 않았다. 코스 알림용 테이블 3개(`course_alerts`, `course_alert_hits`, `course_alert_runs`)는 기존 SQL 파일을 고치지 않고 `mysql-course-alerts.sql`에 따로 만들었다. 팀원의 `ERD.md`에는 아직 넣지 않았다. `build.gradle`에 다음을 추가했다.

| 라이브러리 | 용도 |
| --- | --- |
| `spring-boot-starter-validation` | 코스 API 입력 검증 |
| `caffeine` | 추천·변환 결과 메모리 캐시 |
| `json-schema-validator` | LLM 응답 형식 검증 |
| `h2`, `spring-security-test` | 테스트 전용 |

## 기존 파일에서 바꾼 부분

판매 위치 입력과 아래 화면 수정을 빼면 팀원이 만든 회원·매물·채팅 코드와 공용 화면, DB, 공용 문서는 바꾸지 않는다. 기존 파일에는 아래 내용을 추가만 했다.

| 파일 | 추가한 내용 |
| --- | --- |
| `backend/build.gradle` | 위 라이브러리 |
| `application.properties`, `.env.example` | 추천 설정과 키 항목 |
| `frontend/src/App.vue` | `#/courses`, `#/courses/saved`, `#/courses/alerts`, `#/dev/llm` 화면 연결 |
| `ProductCreateRequest`, `ProductService`, `ProductMapper.xml` | 매물을 등록할 때 이용 장소(지역, 좌표) 저장. 선택 입력이라 없어도 등록된다 |
| `ProductService` | 매물을 등록한 뒤 코스 알림용 `ProductRegisteredEvent`를 냄 (3줄) |
| `frontend/src/TripHeader.vue` | 종 아이콘 패널의 "준비 중" 문구 대신 `NotificationPanel.vue`, 안 읽은 수 표시 |
| `frontend/src/SellListing.vue` | 이용 장소 입력(`LocationPicker.vue`) 연결 |
| `SecurityConfig.java` | 코스 추천 API 4개를 로그인 없이 허용 (저장은 그대로 로그인 필요) |
| `frontend/src/ListingHome.vue` | 가격을 `27,000 대한민국 원` 대신 `27,000원`으로 표시, 사진 출처 한 줄 |
| `frontend/src/ProductDetail.vue` | 관광공사 사진이면 사진 위에 출처 표시 |

`PreviewTab.vue`에는 코스 준비 화면이 남아 있지만 위 화면이 먼저 연결되어 표시되지 않는다.

## 테스트

```sh
cd backend
./gradlew test
```

H2와 모의 LLM을 사용하므로 키와 MySQL 없이 실행되고 외부 API를 호출하지 않는다. 기능별 테스트 외에 다음도 확인한다.

| 테스트 | 확인하는 것 |
| --- | --- |
| `RuleConditionParserRobustnessTest` | 무작위로 섞은 문장 2만 개와 너무 큰 숫자에도 예외가 나지 않음 |
| `OpenAiCompatibleLlmClientTest` | HTTP 오류, HTML이나 깨진 JSON 응답, 본문을 받다가 멈춘 경우에도 제한 시간 안에 실패로 처리함 |
| `RuleConditionEditorTest` | 무작위로 섞은 후속 문장 2만 개로 고쳐도 예외가 없고 결과가 허용 범위 안임 |
| `CombinationEngineRandomTest` | 무작위 매물 500세트에서 예산·시간·숙박 규칙을 지키고, 1등이 모든 조합 중 최고점임 |
| `CourseApiEdgeCaseTest` | LLM이 모두 실패할 때의 전체 흐름, 잘못된 요청, 권한, 20명 동시 요청 |

LLM 실패를 확인하려면 호출의 일부를 일부러 실패시킬 수 있다.

```sh
./gradlew bootRun --args='--tripit.llm.fault-injection.failure-rate=0.3'
```

## 다른 기능과 맞출 점

- **매물 등록**: 지역과 좌표가 없는 매물은 추천에서 제외된다. 판매하기 화면에서 이용 장소를 고르면 추천에 나온다. 매물을 수정할 때는 장소를 바꿀 수 없다.
- **지역 코드**: `products.region`과 `data/regions.json`이 같은 값을 쓴다. 지역을 추가하면 `frontend/src/courseOptions.js`도 함께 바꾼다.
- **거래**: 매물의 상태나 가격을 바꿀 때 지금처럼 `products.version`을 올리면 추천에 바로 반영된다. 추천 쪽에 따로 알릴 필요는 없다.
- **알림**: 종 아이콘 패널은 `notifications` 테이블을 그대로 읽는다. 채팅 등 다른 알림도 이 테이블에 넣으면 함께 보이고, `product_id`가 있으면 매물 상세로 연결된다.
- **구매 직전 확인**: 추천 응답의 매물 `version`을 `products.version`과 비교하면 추천 이후 바뀐 매물을 찾을 수 있다.

## 남은 작업

- [ ] 이용 장소 입력을 매물 담당과 확인하고, 매물 수정 화면에도 추가
- [ ] 실제 사용자 문장을 모아 정확도 다시 측정 (`eval/parse_cases.jsonl`에 추가)
- [ ] 요일 계산과 `1박당` 예산을 보완한 `parse_v3`. 지금 문장에 맞추지 않도록 새로 모은 문장으로 비교한다
