package com.tripit.condition;

public enum ProductType {
    STAY,
    EXPERIENCE,
    TICKET;

    public boolean isStay() {
        return this == STAY;
    }
}
