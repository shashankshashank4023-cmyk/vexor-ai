package com.vexor.analysis.model;

import com.vexor.domain.model.FindingSeverity;

public record CandidateFinding(
        String filePath,
        String enclosingSymbol,
        int lineNumber,
        FindingSeverity severity,
        String cweId,
        String owaspCategory,
        double confidenceScore,
        boolean criticVerified,
        String criticNotes,
        String title,
        String explanation,
        String unifiedPatch
) {}
