package com.tripit.ai.parse;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.HexFormat;
import java.util.Locale;
import org.springframework.stereotype.Component;

/**
 * 캐시 키용 문장 정규화. 공백, 대소문자, 끝 문장부호 차이만 있는 문장을 같은 키로 묶는다.
 */
@Component
public class SentenceNormalizer {

    public String normalize(String sentence) {
        if (sentence == null) {
            return "";
        }
        String s = Normalizer.normalize(sentence, Normalizer.Form.NFC)
                .replace('～', '~')
                .replaceAll("\\s+", " ")
                .trim()
                .toLowerCase(Locale.ROOT);
        return s.replaceAll("[.!?~。]+$", "").trim();
    }

    public String hash(String normalized) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(normalized.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
