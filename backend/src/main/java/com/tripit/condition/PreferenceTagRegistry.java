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
 * 선호 태그 사전 (resources/data/preference-tags.json)과 활동 사전 (resources/data/activities.json).
 * 규칙 파서의 키워드 매칭, 프롬프트의 허용 태그 목록, 코스 점수의 선호 가산에 같이 쓴다.
 * 취향 태그(바다)는 넓은 분위기이고, 활동(서핑)은 매물 하나를 가리키는 좁은 이름이다.
 * "바다는 좋은데 서핑은 싫어"는 바다를 좋아하고 서핑만 빼는 말이다.
 */
@Component
public class PreferenceTagRegistry {

    /** 취향 키워드 바로 뒤에 오는 싫다는 말. "등산은 싫어", "바다는 이제 질렸어", "카페 같은 건 별로" */
    private static final Pattern DISLIKE_AFTER = Pattern.compile(
            "^\\s*(?:같은\\s*(?:건|거|곳은?)|쪽은?|은|는|이|가|도|을|를)?\\s*(?:이제|좀|너무|진짜|정말)?\\s*"
                    + "(?:싫|질렸|질려|지겨|지겹|별로|빼고|말고|제외|피하|피해|안\\s*(?:좋|땡|가고|갈래)|노노|패스)");

    /** 활동 이름 뒤에 붙는 말. "서핑 강습은", "요트 투어 같은 건" */
    private static final String ACTIVITY_SUFFIX = "^(?:\\s*(?:강습|체험|투어|클래스|수업|타기|하기))?"
            + "\\s*(?:같은\\s*(?:건|거)|쪽은?|은|는|이|가|도|을|를)?\\s*(?:하기|타기|하는\\s*건|타는\\s*건)?\\s*(?:이제|좀|너무|진짜|정말)?\\s*";
    private static final Pattern ACTIVITY_DISLIKED = Pattern.compile(ACTIVITY_SUFFIX
            + "(?:싫|질렸|질려|지겨|지겹|별로|빼고|말고|제외|피하|피해|안\\s*(?:좋|땡|할래|하고|해도)|노노|패스|무서|못\\s*(?:해|타))");
    /** "서핑은 꼭 하고 싶어", "요트 투어는 무조건" */
    private static final Pattern ACTIVITY_REQUIRED_AFTER = Pattern.compile(ACTIVITY_SUFFIX
            + "(?:꼭|반드시|무조건|필수|빠지면\\s*안|빼면\\s*안|빼먹지\\s*말)");
    /** "꼭 서핑 해 보고 싶어" */
    private static final Pattern ACTIVITY_REQUIRED_BEFORE = Pattern.compile("(?:꼭|반드시|무조건)\\s*$");

    private final List<TagEntry> tags;
    private final List<ActivityEntry> activities;
    private final Set<String> activityWords;

    @Autowired
    public PreferenceTagRegistry(ObjectMapper objectMapper) {
        this(load(objectMapper, "data/preference-tags.json", new TypeReference<List<TagEntry>>() {
        }), load(objectMapper, "data/activities.json", new TypeReference<List<ActivityEntry>>() {
        }));
    }

    public PreferenceTagRegistry(List<TagEntry> tags) {
        this(tags, List.of());
    }

    public PreferenceTagRegistry(List<TagEntry> tags, List<ActivityEntry> activities) {
        this.tags = List.copyOf(tags);
        this.activities = List.copyOf(activities);
        Set<String> words = new LinkedHashSet<>();
        activities.forEach(a -> {
            words.add(a.name());
            words.addAll(a.keywords());
        });
        this.activityWords = Set.copyOf(words);
    }

    private static <T> T load(ObjectMapper objectMapper, String path, TypeReference<T> type) {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            return objectMapper.readValue(in, type);
        } catch (IOException e) {
            throw new UncheckedIOException(path + "을 읽을 수 없습니다", e);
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
     * 활동 이름(서핑)을 싫다고 한 것은 취향(바다)을 싫어하는 것이 아니므로 넘긴다. 활동은 {@link #readActivities}로 읽는다.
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
                    boolean dislikes = DISLIKE_AFTER.matcher(text.substring(from)).find()
                            || activityWords.contains(word) && ACTIVITY_DISLIKED.matcher(text.substring(from)).find();
                    if (!dislikes) {
                        liked.add(entry.tag());
                    } else if (!activityWords.contains(word)) {
                        disliked.add(entry.tag());
                    }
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

    /**
     * 문장에 나온 활동을 좋아함, 싫어함, 꼭 하고 싶음으로 나눈다. "꼭", "반드시", "무조건"이 붙으면 꼭 하고 싶은 것이다.
     * 같은 활동을 싫다고도 했으면 싫다는 쪽을 따른다.
     */
    public Activities readActivities(String text) {
        Set<String> liked = new LinkedHashSet<>();
        Set<String> disliked = new LinkedHashSet<>();
        Set<String> required = new LinkedHashSet<>();
        for (ActivityEntry entry : activities) {
            Set<String> words = new LinkedHashSet<>(entry.keywords());
            words.add(entry.name());
            for (String word : words) {
                int from = 0;
                for (int at = text.indexOf(word, from); at >= 0; at = text.indexOf(word, from)) {
                    from = at + word.length();
                    String after = text.substring(from);
                    if (ACTIVITY_DISLIKED.matcher(after).find()) {
                        disliked.add(entry.name());
                    } else if (ACTIVITY_REQUIRED_AFTER.matcher(after).find()
                            || ACTIVITY_REQUIRED_BEFORE.matcher(text.substring(Math.max(0, at - 6), at)).find()) {
                        required.add(entry.name());
                    } else {
                        liked.add(entry.name());
                    }
                }
            }
        }
        required.removeAll(disliked);
        liked.removeAll(disliked);
        liked.removeAll(required);
        List<String> order = allActivities();
        return new Activities(order.stream().filter(liked::contains).toList(),
                order.stream().filter(disliked::contains).toList(), order.stream().filter(required::contains).toList());
    }

    /** @param liked 말만 한 활동. @param disliked 싫다고 한 활동. @param required 꼭 하고 싶다고 한 활동 */
    public record Activities(List<String> liked, List<String> disliked, List<String> required) {
    }

    /** 활동 이름과 키워드 전부 (긴 것부터) */
    public List<String> activityWords() {
        return activities.stream().flatMap(a -> java.util.stream.Stream.concat(java.util.stream.Stream.of(a.name()), a.keywords().stream()))
                .distinct().sorted(java.util.Comparator.comparingInt(String::length).reversed()).toList();
    }

    public List<String> allActivities() {
        return activities.stream().map(ActivityEntry::name).toList();
    }

    public boolean isActivity(String name) {
        return activities.stream().anyMatch(a -> a.name().equals(name));
    }

    public String activitiesPromptText() {
        return activities.stream().map(ActivityEntry::name).collect(Collectors.joining(", "));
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

    /** @param name 활동 이름. 매물 규칙 태그(product-tag-rules.json의 activities)와 같다 */
    public record ActivityEntry(String name, List<String> keywords) {
    }
}
