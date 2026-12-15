package com.tripit.course.tag;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * 매물 제목으로 태그를 붙이는 규칙 (resources/data/product-tag-rules.json).
 * 문장에서 취향을 찾는 선호 태그 사전과 태그 이름이 같아, 선호·피할 취향과 매물을 태그로 맞춰 본다.
 */
@Component
public class ProductTagRules {

    public record Rule(String tag, List<String> keywords) {
    }

    /** @param activities 활동 태그 (서핑, 요트 등). 이름은 activities.json의 활동 이름과 같다 */
    record RuleFile(int version, String description, List<Rule> rules, List<Rule> activities) {
    }

    private final int version;
    private final List<Rule> rules;

    @Autowired
    public ProductTagRules(ObjectMapper objectMapper) {
        this(load(objectMapper));
    }

    ProductTagRules(RuleFile file) {
        this.version = file.version();
        List<Rule> all = new java.util.ArrayList<>(file.rules());
        all.addAll(file.activities() == null ? List.of() : file.activities());
        this.rules = List.copyOf(all);
    }

    private static RuleFile load(ObjectMapper objectMapper) {
        try (InputStream in = new ClassPathResource("data/product-tag-rules.json").getInputStream()) {
            return objectMapper.readValue(in, RuleFile.class);
        } catch (IOException e) {
            throw new UncheckedIOException("product-tag-rules.json을 읽을 수 없습니다", e);
        }
    }

    /** 규칙을 바꾸면 올리는 번호. 번호가 다른 매물은 다시 태그한다. */
    public int version() {
        return version;
    }

    /** 제목에 키워드가 있는 태그. 취향 태그 다음에 활동 태그, 규칙 순서대로, 중복 없이. */
    public List<String> tagsOf(String title) {
        if (title == null || title.isBlank()) {
            return List.of();
        }
        return rules.stream()
                .filter(rule -> rule.keywords().stream().anyMatch(title::contains))
                .map(Rule::tag)
                .toList();
    }
}
