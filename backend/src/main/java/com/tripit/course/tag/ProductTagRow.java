package com.tripit.course.tag;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** product_tags 한 줄. tags는 쉼표로 이은 태그이고 붙일 태그가 없으면 빈 문자열이다. */
@Getter
@Setter
@NoArgsConstructor
public class ProductTagRow {

    private long productId;
    private String title;
    private String tags;
}
