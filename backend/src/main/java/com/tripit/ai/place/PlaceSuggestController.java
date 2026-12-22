package com.tripit.ai.place;

import com.tripit.external.ExternalApiException;
import com.tripit.member.MemberLoginInfo;
import com.tripit.member.MemberMapper;
import java.security.Principal;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** 판매하기: 상품명으로 이용 장소를 미리 찾는다. 로그인이 필요하다. 못 찾으면 204. */
@RestController
public class PlaceSuggestController {

    private final PlaceSuggestService service;
    private final MemberMapper memberMapper;

    public PlaceSuggestController(PlaceSuggestService service, MemberMapper memberMapper) {
        this.service = service;
        this.memberMapper = memberMapper;
    }

    @GetMapping("/api/locations/suggest")
    public ResponseEntity<PlaceSuggestService.Suggestion> suggest(@RequestParam("title") String title, Principal principal) {
        if (title.isBlank() || title.length() > 150) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "상품명을 1~150자로 입력해 주세요.");
        }
        MemberLoginInfo member = memberMapper.findByLoginId(principal.getName());
        try {
            return service.suggest(title, member == null ? null : member.getId())
                    .map(ResponseEntity::ok)
                    .orElseGet(() -> ResponseEntity.noContent().build());
        } catch (ExternalApiException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "장소를 검색할 수 없습니다.", e);
        }
    }
}
