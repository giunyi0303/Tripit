package com.tripit.condition;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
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

    /** 취향 키워드 바로 뒤에 오는 싫다는 말. "등산은 싫어", "바다는 이제 질렸어", "카페 같은 건 별로" */
    private static final Pattern DISLIKE_AFTER = Pattern.compile(
            "^\\s*(?:같은\\s*(?:건|거|곳은?)|쪽은?|은|는|이|가|도|을|를)?\\s*(?:이제|좀|너무|진짜|정말)?\\s*"
                    + "(?:싫|질렸|질려|지겨|지겹|별로|빼고|말고|제외|피하|피해|안\\s*(?:좋|땡|가고|갈래)|노노|패스)");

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

    /**
     * 좋아하는 취향과 싫어하는 취향을 나눠 찾는다. 키워드 바로 뒤에 "싫어", "질렸어", "빼고", "말고", "피하고",
     * "별로"가 오면 싫어하는 것으로 본다. 같은 태그를 좋다고도 했으면 싫다는 쪽을 따른다.
     */
    public Split split(String text) {
        Set<String> liked = new LinkedHashSet<>();
        Set<String> disliked = new LinkedHashSet<>();
        for (TagEntry entry : tags) {
            List<String> words = new ArrayList<>(entry.keywords());
            if (!"산".equals(entry.tag())) {
                words.add(entry.tag());
            }
            for (String word : words) {
                int from = 0;
                for (int at = text.indexOf(word, from); at >= 0; at = text.indexOf(word, from)) {
                    from = at + word.length();
                    (DISLIKE_AFTER.matcher(text.substring(from)).find() ? disliked : liked).add(entry.tag());
                }
            }
        }
        liked.removeAll(disliked);
        List<String> order = allTags();
        return new Split(order.stream().filter(liked::contains).toList(), order.stream().filter(disliked::contains).toList());
    }

    /** @param liked 사전 순서. @param disliked 사전 순서 */
    public record Split(List<String> liked, List<String> disliked) {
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
