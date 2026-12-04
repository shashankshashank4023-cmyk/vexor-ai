package com.vexor.domain.model;

public enum OutboxStatus {
    PENDING,
    DISPATCHED,
    CANCELLED,
    FAILED
}
