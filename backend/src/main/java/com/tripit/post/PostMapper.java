package com.tripit.post;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface PostMapper {

    List<PostSummaryResponse> findAll();
}