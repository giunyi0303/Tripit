package com.tripit.common.error;

/**
 * 요청 값은 형식상 맞지만 업무 규칙상 처리할 수 없을 때 (400).
 */
public class InvalidRequestException extends RuntimeException {

    public InvalidRequestException(String message) {
        super(message);
    }
}
