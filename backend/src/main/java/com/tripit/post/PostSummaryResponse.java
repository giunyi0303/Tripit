package com.tripit.post;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class PostSummaryResponse {
    private long id;
    private String title;
    private String authorName;
    private String createdAt;
}
