package com.vexor.domain.model;

public enum ReviewStage {
    QUEUED,
    PARSING,
    SCANNING_STATIC,
    ANALYZING_AI,
    PATCH_PROPOSED,
    VERIFIED,
    OVERRIDDEN,
    FAILED;

    public boolean isTerminal() {
        return this == VERIFIED || this == OVERRIDDEN || this == FAILED;
    }
}
