package com.tripit.condition;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * 선호 태그 사전 (resources/data/preference-tags.json).
 * 규칙 파서의 키워드 매칭, 프롬프트의 허용 태그 목록, 코스 점수의 선호 가산에 같이 쓴다.
 */
@Component
public class PreferenceTagRegistry {

    private final List<TagEntry> tags;

    @Autowired
    public PreferenceTagRegistry(ObjectMapper objectMapper) {
        this(load(objectMapper));
    }

    public PreferenceTagRegistry(List<TagEntry> tags) {
        this.tags = List.copyOf(tags);
    }

    private static List<TagEntry> load(ObjectMapper objectMapper) {
        try (InputStream in = new ClassPathResource("data/preference-tags.json").getInputStream()) {
            return objectMapper.readValue(in, new TypeReference<>() {
            });
        } catch (IOException e) {
            throw new UncheckedIOException("preference-tags.json을 읽을 수 없습니다", e);
        }
    }

    /** 문장에 등장한 키워드를 태그로 바꾼다. 사전 순서대로, 중복 없이. */
    public List<String> findTags(String text) {
        List<String> found = new ArrayList<>();
        for (TagEntry entry : tags) {
            boolean matched = containsTag(text, entry.tag())
                    || entry.keywords().stream().anyMatch(text::contains);
            if (matched) {
                found.add(entry.tag());
            }
        }
        return found;
    }

    /** 상품 제목·태그 문자열이 선호 태그와 맞는지 (점수 가산용). */
    public boolean matches(String preference, String productText) {
        if (productText == null || productText.isBlank()) {
            return false;
        }
        if (containsTag(productText, preference)) {
            return true;
        }
        return tags.stream()
                .filter(t -> t.tag().equals(preference))
                .flatMap(t -> t.keywords().stream())
                .anyMatch(productText::contains);
    }

    /** "산"은 부산, 산책, 해산물에도 들어 있어 태그 글자만으로는 판단하지 않고 키워드로만 찾는다. */
    private static boolean containsTag(String text, String tag) {
        return !"산".equals(tag) && text.contains(tag);
    }

    public List<String> allTags() {
        return tags.stream().map(TagEntry::tag).toList();
    }

    public String toPromptText() {
        return tags.stream().map(TagEntry::tag).collect(Collectors.joining(", "));
    }

    public record TagEntry(String tag, List<String> keywords) {
    }
}
