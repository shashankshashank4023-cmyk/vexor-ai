package com.vexor.domain.service;

import com.vexor.domain.entity.PipelineTelemetryEvent;

public interface TelemetryBroadcastListener {
    void onStageTransition(PipelineTelemetryEvent event);
}
