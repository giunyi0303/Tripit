package com.tripit.external;

/**
 * 외부 API(카카오모빌리티, TourAPI) 호출 실패. 호출하는 쪽은 잡아서 대체 동작으로 넘어간다 (노션 12장).
 */
public class ExternalApiException extends RuntimeException {

    public enum Kind {
        TIMEOUT,
        HTTP_ERROR,
        NETWORK_ERROR,
        /** 응답은 왔지만 형식이 다르거나 결과 코드가 실패 */
        BAD_RESPONSE,
        /** 카카오모빌리티: 경로를 찾을 수 없음 */
        NO_ROUTE
    }

    private final Kind kind;

    public ExternalApiException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public ExternalApiException(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}
