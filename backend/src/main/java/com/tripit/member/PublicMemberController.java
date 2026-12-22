package com.tripit.member;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/members/{memberId}")
public class PublicMemberController {
    private final PublicMemberMapper members;

    @GetMapping("/profile")
    public ResponseEntity<PublicMemberMapper.Profile> profile(@PathVariable long memberId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(requireProfile(memberId));
    }

    private PublicMemberMapper.Profile requireProfile(long memberId) {
        var profile = members.findProfile(memberId);
        if (profile == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return profile;
    }
}
