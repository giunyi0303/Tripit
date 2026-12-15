package com.tripit.course;

/**
 * 후보가 0개일 때 조건 완화 순서 (노션 10장). 한 단계씩 누적해서 적용한다.
 */
public enum Relaxation {

    DATE_PLUS_MINUS_1 {
        @Override
        boolean applicable(SearchSpec spec) {
            return !spec.hasOpenDates() && !spec.fixedFields().contains("dates");
        }

        @Override
        SearchSpec apply(SearchSpec spec) {
            return spec.withFlexibleDays(spec.flexibleDays() + 1);
        }
    },
    NEARBY_REGION {
        @Override
        boolean applicable(SearchSpec spec) {
            return spec.region() != null && !spec.fixedFields().contains("region");
        }

        @Override
        SearchSpec apply(SearchSpec spec) {
            return spec.withIncludeNeighbors(true);
        }
    },
    BUDGET_PLUS_10 {
        @Override
        boolean applicable(SearchSpec spec) {
            return spec.budget() != SearchSpec.NO_BUDGET_LIMIT && !spec.fixedFields().contains("budget");
        }

        @Override
        SearchSpec apply(SearchSpec spec) {
            return spec.withBudget((int) Math.min(Integer.MAX_VALUE, Math.round(spec.budget() * 1.1)));
        }
    };

    boolean applicable(SearchSpec spec) {
        return true;
    }

    abstract SearchSpec apply(SearchSpec spec);
}
