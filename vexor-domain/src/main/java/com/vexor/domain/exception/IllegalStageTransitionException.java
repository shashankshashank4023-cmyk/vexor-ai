package com.vexor.domain.exception;

import com.vexor.domain.model.ReviewStage;

public class IllegalStageTransitionException extends RuntimeException {

    private final ReviewStage currentStage;
    private final ReviewStage targetStage;

    public IllegalStageTransitionException(ReviewStage currentStage, ReviewStage targetStage) {
        super("Invalid pipeline stage transition from %s to %s".formatted(currentStage, targetStage));
        this.currentStage = currentStage;
        this.targetStage = targetStage;
    }

    public ReviewStage getCurrentStage() { return currentStage; }
    public ReviewStage getTargetStage() { return targetStage; }
}
