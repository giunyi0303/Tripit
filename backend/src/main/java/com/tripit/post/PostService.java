package com.tripit.post;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class PostService {
    private final PostMapper postMapper;

    public List<PostSummaryResponse> getPosts() {
        return postMapper.findAll();
    }
}
