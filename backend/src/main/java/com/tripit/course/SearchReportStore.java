package com.tripit.course;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** 최근 추천의 탐색 과정. 개발자 화면용이라 메모리에 최근 200건만 둔다. */
@Component
public class SearchReportStore {

    private static final int MAX_REPORTS = 200;

    private final Map<String, SearchReport> reports = new LinkedHashMap<>(16, 0.75f, false) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, SearchReport> eldest) {
            return size() > MAX_REPORTS;
        }
    };

    public synchronized void save(SearchReport report) {
        reports.put(report.requestId(), report);
    }

    public synchronized Optional<SearchReport> find(String requestId) {
        return Optional.ofNullable(reports.get(requestId));
    }
}
