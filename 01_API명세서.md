# 트립잇 API 명세서

## 인증과 요청 형식

- Vue는 같은 출처의 `/api`로 요청한다. 개발 중에는 Vite가 Spring으로 프록시한다.
- Spring Security가 인증을 세션에 저장하고 브라우저는 세션 쿠키를 전달한다. 인증이 필요한 API의 미로그인 요청은 `401`이다.
- 상태 변경 요청 전 `GET /api/csrf`에서 토큰을 받고, 응답의 `headerName`을 헤더 이름, `token`을 헤더 값으로 사용한다. 로그인·로그아웃 이후에는 새 토큰을 사용한다. CSRF 검증 실패는 `403`이다.
- JSON 요청에는 `Content-Type: application/json`을 사용한다. 로그인은 폼 인코딩을 사용한다.
- 금액은 원 단위 정수다. 매물 등록 시 시차가 포함된 ISO 8601 값을 받고, DB에는 UTC를 저장한다. 내 판매 내역과 상세는 UTC의 `Z` 날짜 문자열을 반환하며 화면은 한국 시간으로 표시한다.

## 회원·세션

| 메서드와 경로 | 인증 | 요청 본문 | 성공 응답 |
| --- | --- | --- | --- |
| `GET /api/csrf` | 공개 | 없음 | `200`, `headerName`, `parameterName`, `token` |
| `POST /api/members` | 공개 | `loginId`, `password`, `email`, `nickname` | `201` |
| `POST /api/login` | 공개 | 폼 필드 `loginId`, `password` | `204`, 세션 생성 |
| `POST /api/logout` | 세션 종료 | 없음 | `204` |
| `GET /api/me` | 필요 | 없음 | `200`, `{ "loginId": "...", "nickname": "..." }` |
| `PATCH /api/me` | 필요 | `nickname` | `200`, 변경된 프로필 |
| `PATCH /api/me/password` | 필요 | `currentPassword`, `newPassword` | `204` |
| `POST /api/me/withdrawal` | 필요 | `currentPassword`, `confirmListingClosure` | `204`, 현재 세션 종료 |

- 가입·변경 시 설정하는 비밀번호는 8~18자다. 비밀번호 변경은 현재 비밀번호가 맞아야 하고 새 비밀번호가 기존과 같으면 `400`이다.
- 닉네임은 앞뒤 공백 제거 후 1~50자다.
- 탈퇴는 현재 비밀번호를 검증하고 회원을 `WITHDRAWN`으로 바꾼다. 판매 중인 매물이 있으면 판매 중지 동의가 필요하다. 동의가 없으면 `409`로 응답하고 계정 상태 변경을 되돌린다. 동의한 경우 해당 매물을 `STOPPED`로 바꾼다.
- 등록과 탈퇴의 동시 요청은 회원 행 잠금으로 처리한다. 주문·결제와 탈퇴의 경합 검증은 주문 구현 범위다.

## 공개 매물 목록과 등록

### `GET /api/products`

판매 상태가 `ON_SALE`이고 판매 마감 전인 매물을 최신 등록순으로 반환한다. 등록 시각이 같으면 매물 ID 내림차순이다. 비로그인 사용자도 조회할 수 있다.

| 쿼리 | 설명 |
| --- | --- |
| `region` | 선택 지역 코드. 예시 `GANGNEUNG`, `BUSAN` |
| `type` | 선택 상품 유형. `STAY`, `EXPERIENCE`, `TICKET` |
| `page` | 0부터 시작. 기본 0 |
| `size` | 1~50. 기본 10 |

응답 구조는 `{ "items": [], "page": 0, "size": 10, "totalElements": 0, "totalPages": 0 }`이다. 각 항목에는 `id`, `title`, `type`, `region`, `regionName`, `price`, `originalPrice`, `thumbnailUrl`, `capacity`, `usageStartAt`, `usageEndAt`, `saleEndsAt`, `latitude`, `longitude`가 들어간다.

### `POST /api/products`

로그인한 회원이 양도 매물을 등록한다. 서버가 세션 사용자에게 해당하는 회원 번호를 `seller_id`로 저장한다. 판매 마감은 현재 시각 이후이며 이용 시작을 넘길 수 없다. 등록 성공 시 `201`을 반환한다.

```json
{
  "title": "강릉 오션뷰 숙소 1박",
  "type": "STAY",
  "price": 85000,
  "originalPrice": 180000,
  "capacity": 2,
  "usageStartAt": "2026-12-19T15:00:00+09:00",
  "usageEndAt": "2026-12-20T11:00:00+09:00",
  "saleEndsAt": "2026-12-19T12:00:00+09:00"
}
```

원가는 생략할 수 있다. 위치 없이 등록한 매물의 지역과 좌표는 DB에 빈 값으로 저장된다.

## 마이페이지 판매 내역

조회와 수정은 세션의 회원 번호로 대상을 제한한다.

| 메서드와 경로 | 성공 응답 |
| --- | --- |
| `GET /api/me/products` | `200`, 매물 배열. 각 항목은 `id`, `title`, `price`, `status`, `saleEndsAt` |
| `GET /api/me/products/{productId}` | `200`, 목록 항목에 `type`, `originalPrice`, `capacity`, `usageStartAt`, `usageEndAt`을 더한 객체 |
| `PATCH /api/me/products/{productId}` | `204`, 판매 중인 본인 매물의 제목·가격·인원·일정 수정 |
| `GET /api/me/products/active-count` | `200`, `{ "activeListingCount": 1 }`. 현재 판매 중이면서 마감 전인 매물 수 |

마감된 매물도 내 목록과 상세에서 조회할 수 있다. DB 상태가 `ON_SALE`이어도 마감 시각이 지나면 응답 상태는 `EXPIRED`다. 상세에서 매물이 없거나 다른 판매자의 매물이면 `404`를 반환한다.

## 코스 추천

세 API 모두 로그인이 필요하다. 오류는 `{ "code": "...", "message": "...", "fieldErrors": [] }` 형식이며 입력 오류는 `400 INVALID_REQUEST`다.

| 메서드와 경로 | 요청 본문 | 성공 응답 |
| --- | --- | --- |
| `POST /api/courses/parse` | `sentence` (500자 이하) | `200`, `conditions`, `missingFields`, `fallback`, `promptVersion` |
| `POST /api/courses/recommend` | 아래 조건 | `200`, `requestId`, `courses`, `fallback`, `relaxed`, `nextAction` |
| `POST /api/courses/reasons` | `requestId` | `200`, `requestId`, `promptVersion`, `reasons` (`rank`, `text`, `reasonSource`) |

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
- 추천 결과는 1시간 보관한다. 지난 `requestId`로 이유를 요청하면 `404 RECOMMEND_RESULT_NOT_FOUND`다.

## 양도 요청 게시판

`GET /api/posts`는 공개 조회 API다. `200`과 `id`, `title`, `authorName`, `createdAt`을 담은 배열을 반환한다. 화면은 개발용 경로 `#/posts`에 있다. 게시글 작성·상세·수정·삭제와 지도·코스 저장·채팅·결제 API는 기획 범위에 남아 있다.
