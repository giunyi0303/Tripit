package com.tripit.ai.llm;

public final class LlmJson {

    private LlmJson() {
    }

    /** 지시를 어기고 ```json 코드 블록이나 앞뒤 설명을 붙인 경우에도 첫 { 부터 마지막 } 까지만 읽는다. */
    public static String extractObject(String content) {
        if (content == null) {
            throw new IllegalArgumentException("content가 null");
        }
        int start = content.indexOf('{');
        int end = content.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new IllegalArgumentException("JSON 객체가 없음");
        }
        return content.substring(start, end + 1);
    }
}
