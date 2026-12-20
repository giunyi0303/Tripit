package com.tripit.product;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ElectronicTicketMapper {

    void insert(@Param("productId") long productId, @Param("pdf") byte[] pdf);

    boolean existsForProduct(@Param("productId") long productId);

    TicketFile findApprovedBuyerTicket(@Param("requestId") long requestId, @Param("loginId") String loginId);

    record TicketFile(byte[] pdf) {}
}
