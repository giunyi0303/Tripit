# TripIt ERD

Spring의 매물 기능은 `com.tripit.product` 패키지에서 관리한다.
Vue는 `/api/products`, `/api/me/products` 경로와 응답 필드를 사용한다.

## 전체 관계

```mermaid
erDiagram
    MEMBERS o|--o{ PRODUCTS : sells
    MEMBERS ||--o{ COURSES : saves
    COURSES ||--o{ COURSE_ITEMS : includes
    PRODUCTS ||--o{ COURSE_ITEMS : referenced_by
    COURSES ||--o{ COURSE_FILLERS : includes
    MEMBERS ||--o{ AI_CALL_LOGS : triggers
    EVAL_CASES ||--o{ EVAL_RESULTS : measured_by
    PRODUCTS ||--o| PRODUCT_EVIDENCE_REVIEWS : has
    MEMBERS o|--o{ PRODUCT_EVIDENCE_REVIEWS : reviews
    PRODUCTS ||--o{ PURCHASE_REQUESTS : receives
    MEMBERS ||--o{ PURCHASE_REQUESTS : requests_as_buyer
    MEMBERS ||--o{ PURCHASE_REQUESTS : receives_as_seller
    PRODUCTS ||--o{ CHAT_ROOMS : discussed_in
    MEMBERS ||--o{ CHAT_ROOMS : buys_in
    MEMBERS ||--o{ CHAT_ROOMS : sells_in
    CHAT_ROOMS ||--o{ CHAT_MESSAGES : contains
    MEMBERS ||--o{ CHAT_MESSAGES : sends
    MEMBERS ||--o{ NOTIFICATIONS : receives
    PRODUCTS o|--o{ NOTIFICATIONS : links_to
    CHAT_ROOMS o|--o{ NOTIFICATIONS : links_to
    COURSES o|--o{ NOTIFICATIONS : links_to

    POSTS {
        bigint id PK
        varchar title
        varchar author_name
        datetime created_at
    }
    MEMBERS {
        bigint id PK
        varchar login_id UK
        varchar password_hash
        varchar email UK
        varchar nickname
        varchar status
        datetime created_at
    }
    PRODUCTS {
        bigint id PK
        bigint seller_id FK
        varchar title
        varchar type
        varchar region
        varchar region_name
        int price
        int original_price
        varchar thumbnail_url
        datetime usage_start_at
        datetime usage_end_at
        int capacity
        decimal latitude
        decimal longitude
        varchar status
        datetime sale_ends_at
        datetime created_at
        int version
    }
    COURSES {
        bigint id PK
        bigint member_id FK
        varchar title
        date start_date
        date end_date
        int people
        int budget
        int total_price
        decimal score
        text reason
        boolean fallback
        datetime created_at
    }
    COURSE_ITEMS {
        bigint id PK
        bigint course_id FK
        bigint product_id FK
        int day_no
        int seq
        int price_snapshot
        int product_version
    }
    COURSE_FILLERS {
        bigint id PK
        bigint course_id FK
        varchar content_id
        varchar content_type
        varchar title
        decimal lat
        decimal lng
        int day_no
        int seq
    }
    AI_CALL_LOGS {
        bigint id PK
        varchar request_id
        bigint member_id FK
        varchar call_type
        varchar prompt_version
        varchar model
        int input_tokens
        int output_tokens
        int latency_ms
        boolean success
        varchar validation_error
        boolean fallback
        datetime created_at
    }
    EVAL_CASES {
        bigint id PK
        text sentence
        json expected_json
        boolean ambiguous
        varchar source
    }
    EVAL_RESULTS {
        bigint id PK
        bigint eval_case_id FK
        varchar prompt_version
        json actual_json
        int correct_fields
        int total_fields
        datetime created_at
    }
    CHAT_ROOMS {
        bigint id PK
        bigint product_id FK
        bigint buyer_id FK
        bigint seller_id FK
        datetime created_at
    }
    CHAT_MESSAGES {
        bigint id PK
        bigint room_id FK
        bigint sender_id FK
        varchar body
        datetime created_at
        datetime read_at
    }
    PRODUCT_EVIDENCE_REVIEWS {
        bigint product_id PK, FK
        varchar evidence_reference
        date usage_date
        int people
        varchar transfer_method
        varchar status
        datetime submitted_at
        bigint reviewer_id FK
        datetime reviewed_at
        varchar review_reason
    }
    PURCHASE_REQUESTS {
        bigint id PK
        bigint product_id FK
        bigint buyer_id FK
        bigint seller_id FK
        int price_snapshot
        varchar status
        datetime reservation_expires_at
        datetime created_at
        datetime updated_at
    }
    NOTIFICATIONS {
        bigint id PK
        bigint member_id FK
        varchar type
        varchar title
        varchar body
        bigint product_id FK
        bigint chat_room_id FK
        bigint course_id FK
        datetime created_at
        datetime read_at
    }
```

## 제약과 후속 구현

- 회원·매물·게시글 조회는 [기본 스키마](mysql-dev.sql)를 사용한다. 이전 매물 테이블은 [이름 변경 마이그레이션](mysql-rename-listings-to-products.sql)으로 이전한다.
- 상품 수정과 탈퇴에 따른 판매 중단은 `version`을 올린다. 코스에는 추천 당시 가격과 버전을 보관한다. 추천 대상은 `ON_SALE`이며 판매 마감 전인 상품이다.
- [코스·채팅·알림 SQL](mysql-planned-features.sql)은 빈 테이블을 만든다. 해당 테이블을 사용하는 API는 후속 작업이다.
- 코스 일정의 두 테이블은 날짜별 순번을 공유한다. 두 테이블을 합친 순번의 배정과 중복 검사는 코스 저장 서비스에서 처리한다.
- 채팅은 매물과 구매자 조합마다 한 방을 사용한다. 방 생성 시 판매자가 상품 소유자인지, 메시지 전송과 읽음 처리 시 로그인한 회원이 참가자인지 서비스에서 확인한다.
- 알림 조회와 읽음 처리는 수신 회원을 기준으로 제한한다.
- 진행 중인 구매 요청은 상품과 구매자 조합마다 한 건만 둔다. 결제 전 철회하거나 결제 기한이 만료된 요청은 이력으로 남기고, 판매 중인 매물에 새 요청을 만들 수 있다. 요청 당시 판매자와 양도 판매가를 저장하며, 수락 후 모의 결제 기한은 `reservation_expires_at`에 기록한다. 모든 시각은 UTC를 사용한다.
- 구매 요청은 `REQUESTED → ACCEPTED → PAID → TRANSFERRED → COMPLETED` 순서로 진행한다. 종료 상태는 `REJECTED`, `CANCELED`, `EXPIRED`, `SOLD_TO_OTHER`다. 판매 완료 시 다른 구매자의 수락 대기 요청은 같은 트랜잭션에서 종료한다. 상품 예약과 요청 수락은 같은 트랜잭션에서 처리할 예정이다.

- 상품마다 현재 증빙 검토 상태 한 건을 관리한다. 증빙 참조값은 내부 자료 식별자이며 실제 예약번호나 QR을 담지 않는다.
