package com.tripit.course;

import com.tripit.common.error.InvalidRequestException;
import com.tripit.condition.CourseConditions;
import com.tripit.condition.ProductType;
import com.tripit.course.product.Product;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 매물 하나를 중심으로 코스를 만들 때의 조건. 매물의 지역과 이용 날짜로 여행을 정하고, 그 매물은 코스에 꼭 넣는다.
 */
public final class AnchorTrip {

    private AnchorTrip() {
    }

    /** 매물을 쓰기 시작하는 날 */
    public static LocalDate firstDay(Product p) {
        return p.getStartAt().toLocalDate();
    }

    /** 매물을 다 쓰는 날. 숙박은 체크아웃하는 날, 자정에 끝나는 체험은 그 전날 */
    public static LocalDate lastDay(Product p) {
        LocalDate end = p.getEndAt().minusMinutes(1).toLocalDate();
        LocalDate first = firstDay(p);
        return p.getType().isStay() ? p.getEndAt().toLocalDate() : end.isBefore(first) ? first : end;
    }

    /**
     * 중심 매물에 맞춘 조건. 비운 지역과 날짜는 매물로 채우고, 지역과 날짜는 조건 완화에서 바꾸지 않게 고정한다.
     * 사용자가 정한 지역·날짜·예산·인원이 매물과 맞지 않으면 무엇이 안 맞는지 알려 준다.
     *
     * @param nights 날짜 대신 정한 여행 길이(박). 날짜도 길이도 없으면 숙박은 그 숙박 기간, 체험은 당일로 본다
     */
    public static CourseConditions conditions(CourseConditions c, Integer nights, Product anchor) {
        LocalDate from = firstDay(anchor);
        LocalDate to = lastDay(anchor);
        String region = c.region() == null ? anchor.getRegionCode() : c.region();
        if (!region.equals(anchor.getRegionCode())) {
            throw new InvalidRequestException("고른 지역과 이 매물의 지역이 달라요. 지역을 비우거나 매물이 있는 지역으로 바꿔 주세요.");
        }
        LocalDate start = c.startDate();
        LocalDate end = c.endDate();
        int length = nights != null ? nights : (int) ChronoUnit.DAYS.between(from, to);
        if (start == null && end == null) {
            start = from;
            end = max(from.plusDays(length), to);
        } else if (end == null) {
            end = max(start.plusDays(nights != null ? nights : 1), to);
        } else if (start == null) {
            start = min(end.minusDays(nights != null ? nights : 1), from);
        }
        if (from.isBefore(start) || to.isAfter(end)) {
            throw new InvalidRequestException("이 매물은 " + from + (to.equals(from) ? "" : " ~ " + to)
                    + "에 이용해요. 이 날짜가 들어가게 여행 날짜를 바꿔 주세요.");
        }
        if (c.budget() != null && c.budget() < anchor.getTransferPrice()) {
            throw new InvalidRequestException("예산이 이 매물 가격(" + NumberFormat.getInstance(Locale.KOREA).format(anchor.getTransferPrice())
                    + "원)보다 적어요.");
        }
        if (c.people() != null && c.people() > anchor.getPeople()) {
            throw new InvalidRequestException("이 매물은 " + anchor.getPeople() + "명까지 이용할 수 있어요.");
        }
        List<ProductType> types = c.productTypes();
        if (!types.isEmpty() && !types.contains(anchor.getType())) {
            types = new ArrayList<>(types);
            types.add(anchor.getType());
        }
        List<String> fixed = new ArrayList<>(c.fixedFields());
        for (String field : List.of("dates", "region")) {
            if (!fixed.contains(field)) {
                fixed.add(field);
            }
        }
        return new CourseConditions(start, end, c.people(), c.budget(), region, types, c.preferences(), 0, c.avoid(),
                c.pace(), fixed, c.requiredActivities(), c.stayPolicy(), c.travelStyle());
    }

    private static LocalDate max(LocalDate a, LocalDate b) {
        return a.isAfter(b) ? a : b;
    }

    private static LocalDate min(LocalDate a, LocalDate b) {
        return a.isBefore(b) ? a : b;
    }
}
