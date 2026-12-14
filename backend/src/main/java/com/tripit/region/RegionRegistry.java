package com.tripit.region;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * resources/data/regions.json을 읽어 지역 코드와 별칭을 관리한다.
 * 지역 코드 체계가 바뀌면 이 파일만 바꾸면 된다.
 */
@Component
public class RegionRegistry {

    private final Map<String, Region> byCode;
    /** 긴 별칭부터 매칭해야 "제주도"가 "제주"보다 먼저 잡힌다. */
    private final List<AliasEntry> aliasesByLength;

    @Autowired
    public RegionRegistry(ObjectMapper objectMapper) {
        this(load(objectMapper));
    }

    public RegionRegistry(List<Region> regions) {
        this.byCode = regions.stream()
                .collect(Collectors.toMap(Region::code, r -> r, (a, b) -> a, LinkedHashMap::new));
        List<AliasEntry> entries = new ArrayList<>();
        for (Region region : regions) {
            entries.add(new AliasEntry(region.name(), region.code()));
            region.aliases().forEach(alias -> entries.add(new AliasEntry(alias, region.code())));
        }
        entries.sort(Comparator.comparingInt((AliasEntry e) -> e.alias().length()).reversed());
        this.aliasesByLength = List.copyOf(entries);
    }

    private static List<Region> load(ObjectMapper objectMapper) {
        try (InputStream in = new ClassPathResource("data/regions.json").getInputStream()) {
            return objectMapper.readValue(in, new TypeReference<>() {
            });
        } catch (IOException e) {
            throw new UncheckedIOException("regions.json을 읽을 수 없습니다", e);
        }
    }

    public boolean exists(String code) {
        return code != null && byCode.containsKey(code);
    }

    public Optional<Region> find(String code) {
        return Optional.ofNullable(byCode.get(code));
    }

    public List<String> neighbors(String code) {
        return find(code).map(Region::neighbors).orElse(List.of());
    }

    public List<Region> all() {
        return List.copyOf(byCode.values());
    }

    /**
     * 문장에서 지역 별칭이 나온 위치를 모두 찾는다. 겹치는 매칭은 긴 별칭이 이긴다.
     */
    public List<RegionMention> findMentions(String text) {
        boolean[] used = new boolean[text.length()];
        List<RegionMention> mentions = new ArrayList<>();
        for (AliasEntry entry : aliasesByLength) {
            int from = 0;
            while (true) {
                int idx = text.indexOf(entry.alias(), from);
                if (idx < 0) {
                    break;
                }
                int end = idx + entry.alias().length();
                if (!anyUsed(used, idx, end)) {
                    for (int i = idx; i < end; i++) {
                        used[i] = true;
                    }
                    mentions.add(new RegionMention(entry.code(), entry.alias(), idx, end));
                }
                from = idx + 1;
            }
        }
        mentions.sort(Comparator.comparingInt(RegionMention::start));
        return mentions;
    }

    private static boolean anyUsed(boolean[] used, int start, int end) {
        for (int i = start; i < end; i++) {
            if (used[i]) {
                return true;
            }
        }
        return false;
    }

    /** 프롬프트의 {regionCodes} 자리에 들어갈 목록. */
    public String toPromptText() {
        return byCode.values().stream()
                .map(r -> r.aliases().isEmpty()
                        ? r.code() + ": " + r.name()
                        : r.code() + ": " + r.name() + " (별칭: " + String.join(", ", r.aliases()) + ")")
                .collect(Collectors.joining("\n"));
    }

    private record AliasEntry(String alias, String code) {
    }

    public record RegionMention(String code, String alias, int start, int end) {
    }
}
