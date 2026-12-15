package com.tripit.external.location;

import com.tripit.external.ExternalApiException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** 매물을 등록할 때 이용 장소를 찾는다. 로그인이 필요하다. */
@RestController
@RequiredArgsConstructor
public class LocationController {

    private final KakaoLocalClient client;

    @GetMapping("/api/locations")
    public List<Location> search(@RequestParam("query") String query) {
        if (query.isBlank() || query.length() > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "장소 이름이나 주소를 1~100자로 입력해 주세요.");
        }
        try {
            return client.search(query.strip());
        } catch (ExternalApiException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "장소를 검색할 수 없습니다.", e);
        }
    }
}
