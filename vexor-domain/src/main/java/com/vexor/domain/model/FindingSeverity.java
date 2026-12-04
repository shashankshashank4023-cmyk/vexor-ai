package com.vexor.domain.model;

public enum FindingSeverity {
    INFO(2),
    LOW(6),
    MEDIUM(15),
    HIGH(28),
    CRITICAL(45);

    private final int defaultRiskWeight;

    FindingSeverity(int defaultRiskWeight) {
        this.defaultRiskWeight = defaultRiskWeight;
    }

    public int getDefaultRiskWeight() {
        return defaultRiskWeight;
    }

    public boolean isBlocking() {
        return this == HIGH || this == CRITICAL;
    }
}
