# Trip:It LLM · 코스 추천

여행 조건을 문장이나 폼으로 받아, 판매 중인 매물을 조합한 코스를 최대 3개 추천하는 기능을 정리한 문서다. 서비스 소개와 실행 방법은 [전체 README](../README.md), 테이블은 [ERD](db/ERD.md)에서 관리한다.

- [현재 상태](#현재-상태)
- [전체 흐름](#전체-흐름)
- [API](#api)
- [LLM 사용 원칙](#llm-사용-원칙)
- [키 설정](#키-설정)
- [문장 → 조건 변환](#문장--조건-변환)
- [코스 조합](#코스-조합)
- [추천 이유 생성](#추천-이유-생성)
- [코스 저장](#코스-저장)
- [실패 시 동작](#실패-시-동작)
- [캐시](#캐시)
- [호출 기록](#호출-기록)
- [코드 위치](#코드-위치)
- [추가한 라이브러리](#추가한-라이브러리)
- [기존 파일에서 바꾼 부분](#기존-파일에서-바꾼-부분)
- [테스트](#테스트)
- [다른 기능과 맞출 점](#다른-기능과-맞출-점)
- [남은 작업](#남은-작업)

## 현재 상태

| 기능 | 상태 |
| --- | --- |
| 문장 → 조건 변환 | 구현, GMS `gpt-4.1-mini` 실제 호출 확인 |
| 매물 조합 코스 추천 | 구현, MySQL 확인 |
| 추천 이유 생성 | 구현, GMS 실제 호출 확인 |
| 이동시간 (카카오모빌리티) | 구현, 실제 호출 확인 |
| 주변 관광지·음식점 (TourAPI) | 구현, 실제 호출 확인 |
| 코스 저장·목록·상세·삭제 | 구현, MySQL 확인 |
| Vue 화면 (`#/courses`, `#/courses/saved`) | 연결 |

## 전체 흐름

```text
문장 입력 ── POST /api/courses/parse
              LLM → 스키마 검증 → 업무 규칙 검증 ─ 실패 → 규칙 파서
    ↓ 조건 확인·수정 (폼에 직접 입력해도 된다)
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

모든 코스 API는 로그인이 필요하다. 오류는 `{ "code": "...", "message": "...", "fieldErrors": [] }` 형식이며 입력 오류는 `400 INVALID_REQUEST`다.

| 메서드와 경로 | 요청 본문 | 성공 응답 |
| --- | --- | --- |
| `POST /api/courses/parse` | `sentence` (500자 이하) | `200`, `conditions`, `missingFields`, `fallback`, `promptVersion` |
| `POST /api/courses/recommend` | 아래 조건 | `200`, `requestId`, `courses`, `fallback`, `relaxed`, `nextAction` |
| `POST /api/courses/reasons` | `requestId` | `200`, `requestId`, `promptVersion`, `reasons` (`rank`, `text`, `reasonSource`) |
| `POST /api/courses` | `requestId`, `rank` | `201`, `id` |
| `GET /api/courses/me` | 없음 | `200`, 코스 배열 (`id`, `title`, `startDate`, `endDate`, `people`, `totalPrice`, `itemCount`, `changedItemCount`, `savedAt`) |
| `GET /api/courses/{id}` | 없음 | `200`, 코스 정보와 `reason`, `items`, `fillers` |
| `DELETE /api/courses/{id}` | 없음 | `204` |

`recommend`의 요청 본문은 다음과 같다.

```json
{
  "startDate": "2026-12-22",
  "endDate": "2026-12-23",
  "people": 2,
  "budget": 300000,
  "region": "GANGNEUNG",
  "productTypes": ["STAY", "EXPERIENCE"],
  "preferences": ["바다"],
  "flexibleDays": 0
}
```

- 날짜, 인원(1~10), 예산은 필수다. `region`이 `null`이면 모든 지역, `productTypes`가 비어 있으면 모든 유형에서 찾는다. `flexibleDays`는 0~7이다.
- 후보는 `ON_SALE`이고 마감 전이며 지역과 좌표가 있는 매물이다. 코스는 최대 3개이고 코스 하나는 한 지역 안에서 만든다.
- 각 코스에는 `rank`, `startDate`, `endDate`, `region`, `items`, `fillers`, `totalPrice`, `totalOriginPrice`, `score`, `travelEstimated`가 들어간다. `items`와 `fillers`는 `dayNo`별로 `seq` 순번을 나눠 쓴다. 코스의 시각은 한국 시간이며 시차 표기가 없다.
- 조건에 맞는 코스가 없으면 날짜 ±1일, 가까운 지역, 예산 +10% 순으로 넓히고 적용한 항목을 `relaxed`에 담는다. 그래도 없으면 `courses`가 비고 `nextAction`은 `WRITE_WANTED_POST`다.
- 추천 결과는 1시간 보관한다. 지난 `requestId`로 이유를 요청하거나 저장하면 `404 RECOMMEND_RESULT_NOT_FOUND`다.
- 저장한 코스가 없거나 다른 회원의 코스면 조회와 삭제 모두 `404 COURSE_NOT_FOUND`다.

## 양도 요청 게시판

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

`LLM_PROVIDER=openai`일 때 주소, 키, 모델 중 하나라도 비어 있으면 서버가 시작되지 않는다. 시작 로그의 `LLM provider=... model=...`에서 적용된 값을 확인할 수 있다.

## 문장 → 조건 변환

`ConditionParseService`가 다음 순서로 처리한다.

1. 같은 날 같은 문장의 결과가 캐시에 있으면 바로 반환한다.
2. 기준일, 지역 목록, 선호 태그, JSON 스키마를 프롬프트에 넣어 LLM을 호출한다.
3. JSON 스키마로 형식을 검증한다.
4. 과거 날짜, 14박 초과, 인원 범위, 없는 지역 코드 같은 업무 규칙을 검증한다.
5. 하나라도 실패하면 규칙 파서(`RuleConditionParser`) 결과로 대체하고 `fallback=true`로 알린다.

비어 있는 필수 값(`missingFields`)은 LLM 응답 대신 서버가 다시 계산한다.

| 설정 | 값 |
| --- | --- |
| 프롬프트 | `prompts/parse_v2.txt` (`tripit.ai.parse.prompt-version`) |
| 응답 스키마 | `schema/parse-output.schema.json` |
| 응답 제한 시간 | 6초 (`tripit.ai.parse.timeout`) |
| 연결 제한 시간 | 3초 (`tripit.llm.openai.connect-timeout`, 추천 이유에도 적용) |

응답 제한은 처음에 3초였지만 GMS를 거친 실제 호출이 1.5~4.1초 걸려 6초로 늘렸다. 연결 제한은 1초일 때 서버 시작 후 첫 호출이 실패한 적이 있어 3초로 늘렸고, 이후 서버를 4번 새로 켜서 8회 호출한 결과 모두 성공했다(2026-12-14).

## 코스 조합

### 후보 조회

`products`에서 `ON_SALE`, 판매 마감 전, 지역과 좌표가 있는 매물 중 기간·인원·예산에 맞는 것을 할인율 순으로 지역당 30개까지 읽는다. 지역이 "어디든"이면 후보가 많은 지역 3곳을 찾는다. 코스 하나는 한 지역 안에서만 만든다.

DB의 UTC 시각은 조회할 때 한국 시간으로 바꿔 계산한다.

### 조합 규칙

- 총액은 예산을 넘지 않고, 매물의 이용 시간은 겹치지 않는다.
- 같은 밤에는 숙박을 하나만 넣고, 체험·이용권은 하루 2개까지 넣는다.
- 같은 날 이동 거리는 직선거리 합계 60km까지 허용한다.
- 최종 후보는 카카오모빌리티 이동시간으로 다시 확인하고, 시간이 맞지 않는 코스는 다음 후보로 바꾼다.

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

코스가 없으면 날짜 ±1일, 가까운 지역, 예산 +10% 순으로 조건을 누적해 넓힌다. 적용한 단계는 응답의 `relaxed`에 담기고 화면에도 표시된다.

### 이동시간 표시

`ScheduleTravel`이 일정에 보이는 순서대로 바로 앞 장소에서 걸리는 자동차 시간을 구한다. 추천 응답과 저장한 코스 상세가 같은 방식을 쓴다.

| 구간 | 계산 | 화면 표시 |
| --- | --- | --- |
| 매물 → 매물 | 카카오모빌리티 | 이동 29분 |
| 주변 장소가 낀 구간 | 직선거리 추정 | 이동 약 10분 |
| 그날 첫 장소 | 전날 밤 숙소에서 출발 | 숙소에서 13분 |
| 전날 숙박이 없는 날의 첫 장소 | 출발지를 알 수 없음 | 표시 안 함 |

응답의 `travelMinutesFromPrev`가 분, `travelMinutesEstimated`가 추정 여부다. 주변 장소까지 경로 API로 구하면 호출이 크게 늘어 추정값을 쓴다.

### 주변 장소

매물 사이에 2시간 이상 비면 반경 5km 안의 관광지·음식점을 하루 3곳까지 채운다. 결제 대상이 아니므로 `fillers`에 따로 담는다.

이동시간 검증과 주변 장소는 각각 2초까지 기다린다(`tripit.course.verify.deadline`, `tripit.course.filler.deadline`). 처음에 1초였지만 서버 시작 후 첫 호출이 시간을 넘긴 적이 있어 늘렸다. 이후 서버를 4번 새로 켜서 확인한 첫 추천은 0.9~1.1초였고 실패는 없었다(2026-12-14).

## 추천 이유 생성

`ReasonService`가 코스마다 LLM을 병렬로 호출한다. 할인액과 할인율은 서버가 계산해 넘기고, LLM에는 해당 코스의 데이터만 준다. 프롬프트는 `prompts/reason_v1.txt`, 제한 시간은 5초다.

`ReasonFactChecker`가 문장 속 값을 코스 데이터와 대조한다.

| 대조 항목 | 통과 기준 |
| --- | --- |
| 금액 | 총액·원가·할인액·예산·매물 가격 중 하나와 일치. `8만 원`처럼 반올림한 값도 허용 |
| 할인율 | 코스나 매물의 할인율, 예산 사용률과 1%p 이내 |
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

## 실패 시 동작

| 상황 | 동작 |
| --- | --- |
| 문장 변환 LLM 실패·시간 초과 | 규칙 파서 결과 사용 |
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

같은 조건의 추천 결과를 꺼낼 때 매물이 모두 판매 중이고 `products.version`이 그대로인지 DB에서 확인한다. 하나라도 바뀌었으면 다시 추천한다. 새 매물은 최대 10분 뒤 같은 조건의 추천에 반영된다.

## 호출 기록

LLM 호출은 `ai_call_logs`에 남는다. 문장 변환은 요청마다, 추천 이유는 코스마다 한 행이다.

```sql
SELECT call_type, model, input_tokens, output_tokens, latency_ms, success, validation_error
FROM ai_call_logs
ORDER BY id DESC
LIMIT 10;
```

- `success=1`이면 LLM 결과를 그대로 사용한 것이다. 실패 원인은 `validation_error`에 남는다.
- `model`이 `mock`이면 모의 응답, `cache`면 캐시 적중, `unknown`이면 응답을 받지 못한 호출이다.

`gpt-4.1-mini` 실제 호출 기준(2026-12-14)이다. 횟수가 적어 참고용으로만 본다.

| 종류 | 입력 토큰 | 출력 토큰 | 응답 시간 |
| --- | ---: | ---: | ---: |
| 문장 변환 | 약 2,550 | 50~80 | 1.5~4.1초 |
| 추천 이유 (코스당) | 570~620 | 50~80 | 1.7~3.4초 |

## 코드 위치

`backend/src/main/java/com/tripit` 아래에 있다.

| 패키지 | 역할 |
| --- | --- |
| `ai/llm` | LLM 호출, 모의 응답, 장애 주입 |
| `ai/parse` | 문장 → 조건 변환, 검증, 규칙 파서 |
| `ai/reason` | 추천 이유 생성, 사실 대조, 템플릿 |
| `ai/prompt`, `ai/log` | 프롬프트 읽기, 호출 기록 |
| `course` | 추천 API, 후보 조회, 조건 완화 |
| `course/engine` | 조합 탐색, 점수, 다양성 선택 |
| `course/travel`, `course/filler`, `course/cache` | 이동시간 검증, 주변 장소, 추천 캐시 |
| `external` | 카카오모빌리티, TourAPI 호출 |
| `course/saved` | 코스 저장·조회·삭제 |
| `region`, `condition` | 지역 목록, 여행 조건, 선호 태그 |
| `common/cache`, `common/config` | 캐시 구현과 설정, `tripit.*` 설정값 등록, 호출 기록용 비동기 스레드, 기준 시각(한국 시간) |
| `common/error` | 코스 API 전용 오류 응답. 회원·매물 API에는 적용되지 않는다 |

프롬프트·스키마·지역 데이터는 `src/main/resources`의 `prompts`, `schema`, `data`에 있고, SQL은 `mappers`의 `CourseProductMapper.xml`(후보 조회), `SavedCourseMapper.xml`(코스 저장), `AiCallLogMapper.xml`(호출 기록)에 있다. 화면은 `frontend/src`의 `CourseRecommend.vue`, `SavedCourses.vue`, `CourseRecommend.css`, `courseOptions.js`다.

프롬프트를 고칠 때는 기존 파일을 덮어쓰지 않고 `parse_v3.txt`처럼 새 버전을 만든 뒤 `prompt-version`을 바꾼다. 버전이 호출 기록에 남아 결과를 비교할 수 있다.

## 추가한 라이브러리

Java, Spring Boot, MyBatis, Vue 버전과 DB 테이블 구조는 바꾸지 않았고 프론트엔드 패키지도 추가하지 않았다. `build.gradle`에 다음을 추가했다.

| 라이브러리 | 용도 |
| --- | --- |
| `spring-boot-starter-validation` | 코스 API 입력 검증 |
| `caffeine` | 추천·변환 결과 메모리 캐시 |
| `json-schema-validator` | LLM 응답 형식 검증 |
| `h2`, `spring-security-test` | 테스트 전용 |

## 기존 파일에서 바꾼 부분

팀원이 만든 회원·매물·채팅 코드와 공용 화면, DB, 공용 문서는 바꾸지 않는다. 기존 파일에는 아래 내용을 추가만 했다.

| 파일 | 추가한 내용 |
| --- | --- |
| `backend/build.gradle` | 위 라이브러리 |
| `application.properties`, `.env.example` | 추천 설정과 키 항목 |
| `frontend/src/App.vue` | `#/courses`와 `#/courses/saved` 화면 연결 (4줄) |

`PreviewTab.vue`에는 코스 준비 화면이 남아 있지만 위 화면이 먼저 연결되어 표시되지 않는다.

## 테스트

```sh
cd backend
./gradlew test
```

H2와 모의 LLM을 사용하므로 키와 MySQL 없이 실행되고 외부 API를 호출하지 않는다.

LLM 실패를 확인하려면 호출의 일부를 일부러 실패시킬 수 있다.

```sh
./gradlew bootRun --args='--tripit.llm.fault-injection.failure-rate=0.3'
```

## 다른 기능과 맞출 점

- **매물 등록**: 지역과 좌표가 없는 매물은 추천에서 제외된다. 현재 판매하기 화면에는 위치 입력이 없어 새로 등록한 매물이 추천되지 않는다.
- **지역 코드**: `products.region`과 `data/regions.json`이 같은 값을 쓴다. 지역을 추가하면 `frontend/src/courseOptions.js`도 함께 바꾼다.
- **거래**: 매물의 상태나 가격을 바꿀 때 지금처럼 `products.version`을 올리면 추천에 바로 반영된다. 추천 쪽에 따로 알릴 필요는 없다.
- **구매 직전 확인**: 추천 응답의 매물 `version`을 `products.version`과 비교하면 추천 이후 바뀐 매물을 찾을 수 있다.

## 남은 작업

- [ ] 판매하기 화면의 위치 입력 (매물 담당과 협의)
- [ ] 시연용 매물 늘리기 (현재 7건)
- [ ] 실제 사용자 문장을 모아 변환 정확도 측정 (`eval_cases`, `eval_results`)
