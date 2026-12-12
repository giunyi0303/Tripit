# 트립잇 1차 API 명세서

상태: 구현 전 초안  
구성: Vue · Spring Boot · MyBatis · MySQL · 카카오맵

## 1. 범위와 화면 연결

| 화면 | 사용자 동작 | API |
| --- | --- | --- |
| 홈 | 판매 중인 매물을 최신순으로 카드에 표시 | `GET /api/listings?page=0&size=5` |
| 매물 목록·지도 | 지역·유형을 고르고 목록과 마커를 확인 | `GET /api/listings` |
| 매물 목록·지도 | 카드나 마커를 선택 | 프론트에서 같은 `listing.id`의 카드와 마커를 강조 |
| 양도 요청 게시판 | 목록과 글ㅎ을 보고 글을 작성·수정·삭제 | `GET /api/posts`, `GET /api/posts/{postId}`, `POST /api/posts`, `PATCH /api/posts/{postId}`, `DELETE /api/posts/{postId}` |

홈 배너와 메뉴는 Vue에서 구성한다. 코스 추천, 결제, 채팅, 매물 등록은 1차 범위 이후에 추가한다. 매물은 MySQL 개발용 초기 데이터로 준비한다.

## 2. 공통 규칙

- 기본 경로는 `/api`다. Vue는 상대 URL로 요청하고 로컬 개발 중에는 이 경로를 Spring으로 프록시한다.
- JSON 요청에는 `Content-Type: application/json`을 사용한다. ID는 숫자, 금액은 원 단위 정수다.
- 시간은 ISO 8601 오프셋 형식으로 응답한다. 예를 들어 `2026-12-19T15:00:00+09:00`이다.
- 목록은 0부터 시작하는 `page`와 `size`를 사용한다. 기본값은 `0`, `10`이며 `size`는 1~50을 허용한다. 최신 등록순이며, 등록 시각이 같으면 ID 내림차순이다.
- 조회 결과가 없으면 `200 OK`와 빈 `items` 배열을 반환한다. 잘못된 조건·입력값은 `400`, 없는 글은 `404`로 응답한다.

## 3. 매물 목록과 지도 데이터

### GET /api/listings

판매 중이고 판매 마감 시각이 지나지 않은 매물을 반환한다. 홈과 지도에서는 같은 응답 구조를 사용한다.

| 쿼리 파라미터 | 필수 | 설명 |
| --- | --- | --- |
| `region` | 아니요 | 지역 코드. 1차 시드 예시 `GANGNEUNG`, `BUSAN`. 생략하면 전체 지역 |
| `type` | 아니요 | `STAY`(숙박), `EXPERIENCE`(체험), `TICKET`(입장권·이용권) |
| `page`, `size` | 아니요 | 공통 페이지 규칙 적용 |

```http
GET /api/listings?region=GANGNEUNG&page=0&size=10
```

**200 OK**

```json
{
  "items": [
    {
      "id": 101,
      "title": "강릉 오션뷰 숙소 1박",
      "type": "STAY",
      "region": "GANGNEUNG",
      "regionName": "강릉",
      "price": 85000,
      "originalPrice": 180000,
      "thumbnailUrl": "/images/demo/gangneung-stay.jpg",
      "usageStartAt": "2026-12-19T15:00:00+09:00",
      "usageEndAt": "2026-12-20T11:00:00+09:00",
      "capacity": 2,
      "latitude": 37.8987,
      "longitude": 128.8295
    }
  ],
  "page": 0,
  "size": 10,
  "totalElements": 1,
  "totalPages": 1
}
```

- `thumbnailUrl`의 `/images/demo/`는 Vue가 제공하는 가상 이미지 경로다. 이미지가 없으면 `null`을 받고 기본 이미지로 대체한다.
- `originalPrice`는 원가 정보가 없으면 `null`이다. 할인율은 원가가 판매가보다 큰 경우에만 화면에서 표시한다.
- Spring은 DB의 좌표를 JSON 숫자로 반환한다. Vue는 받은 매물을 카드와 지도 마커에 함께 사용한다. 카카오맵 SDK 로딩과 마커 렌더링은 Vue가 처리한다.
- 1차 지도는 **현재 응답 페이지의 매물**을 표시한다. 지역·유형·페이지를 바꾸면 목록과 지도 마커를 함께 갱신한다. 지도 이동에 따른 재검색은 1차 이후 범위다.

## 4. 양도 요청 게시판

게시판 주제는 **양도 구해요**로 고정한다. 1차의 작성·수정·삭제는 팀 로컬 환경에서 샘플 사용자로 확인한다. 공유 서버에서 쓰기 기능을 열기 전에는 인증과 작성자 권한 검증을 연결한다. 작성자 ID를 요청 본문으로 받지 않는다.

| 메서드와 경로 | 요청 | 성공 응답 |
| --- | --- | --- |
| `GET /api/posts` | 선택 쿼리 `page`, `size` | `200 OK` · 게시글 목록 |
| `GET /api/posts/{postId}` | 경로 변수 `postId` | `200 OK` · 게시글 상세 |
| `POST /api/posts` | `title`, `content` 모두 필수 | `201 Created` · 등록된 게시글 상세 |
| `PATCH /api/posts/{postId}` | 바꿀 `title` 또는 `content`, 최소 1개 | `200 OK` · 수정된 게시글 상세 |
| `DELETE /api/posts/{postId}` | 경로 변수 `postId` | `204 No Content` · 응답 본문 없음 |

### 목록 응답 예시

```json
{
  "items": [
    {
      "id": 301,
      "title": "12월 19일 강릉 체험권 구해요",
      "authorName": "여행자",
      "createdAt": "2026-12-10T14:00:00+09:00"
    }
  ],
  "page": 0,
  "size": 10,
  "totalElements": 1,
  "totalPages": 1
}
```

### 등록 요청과 상세 응답

```http
POST /api/posts
Content-Type: application/json
```

```json
{
  "title": "12월 19일 강릉 체험권 구해요",
  "content": "오후 2시 이후에 두 명이 이용할 수 있는 체험권을 찾습니다."
}
```

**201 Created**

```json
{
  "id": 301,
  "title": "12월 19일 강릉 체험권 구해요",
  "content": "오후 2시 이후에 두 명이 이용할 수 있는 체험권을 찾습니다.",
  "authorName": "여행자",
  "createdAt": "2026-12-10T14:00:00+09:00",
  "updatedAt": "2026-12-10T14:00:00+09:00"
}
```

제목은 공백을 제거한 뒤 1~100자, 본문은 1~2,000자로 제한한다. `PATCH`에서 생략된 값은 유지하고, 전달된 값이 빈 문자열 또는 `null`이면 `400`을 반환한다. 삭제 후 목록에서 글이 사라지고, 동일 ID 상세 조회에는 `404`를 반환한다.

## 5. 오류 응답

```json
{
  "code": "INVALID_INPUT",
  "message": "제목을 입력해 주세요.",
  "field": "title"
}
```

| HTTP 상태 | 코드 | 예시 |
| --- | --- | --- |
| 400 | `INVALID_INPUT` | 빈 제목, 지원하지 않는 상품 유형, 음수 페이지 |
| 404 | `POST_NOT_FOUND` | 게시글 ID가 없거나 삭제됨 |

`field`는 오류가 입력 항목 하나에 대응할 때만 포함한다. Vue는 응답 문구를 표시하며, 네트워크 오류에는 다시 시도할 수 있는 안내를 별도로 보여준다.

## 6. 첫 구현 순서와 완료 기준

1. MySQL에 강릉 숙소 1건, 강릉 체험 1건, 부산 매물 1건을 좌표와 함께 넣는다.
2. Spring의 `GET /api/listings`를 연결해 Vue 홈에 매물 카드가 표시되게 한다.
3. 지도와 목록이 같은 API 응답을 사용하게 한다. 강릉을 선택하면 강릉 매물만 목록과 지도에 남고, 마커를 누르면 같은 ID의 카드가 강조된다.
4. 양도 요청 게시판의 목록·상세·등록을 연결하고, 수정·삭제까지 확인한다. 글이 없을 때의 빈 화면과 제목 누락 오류도 확인한다.
