package com.tripit.product;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ElectronicTicketMapper {

    void insert(@Param("productId") long productId, @Param("contents") byte[] contents,
                @Param("mediaType") String mediaType);

    boolean existsForProduct(@Param("productId") long productId);

    TicketFile findApprovedBuyerTicket(@Param("requestId") long requestId, @Param("loginId") String loginId);

    record TicketFile(byte[] contents, String mediaType) {}
}
