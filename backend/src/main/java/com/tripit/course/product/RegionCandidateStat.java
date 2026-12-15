package com.tripit.course.product;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class RegionCandidateStat {

    private String regionCode;
    private long candidateCount;
    private double avgDiscount;
}
