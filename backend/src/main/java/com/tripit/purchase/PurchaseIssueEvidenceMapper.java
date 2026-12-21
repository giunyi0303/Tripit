package com.tripit.purchase;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface PurchaseIssueEvidenceMapper {

    void insert(@Param("requestId") long requestId, @Param("image") Image image);

    List<EvidenceItem> findItems(@Param("requestId") long requestId);

    Image findImage(@Param("requestId") long requestId, @Param("evidenceId") long evidenceId);

    record Image(String mediaType, byte[] contents) {}

    record EvidenceItem(String id, String mediaType) {}
}
