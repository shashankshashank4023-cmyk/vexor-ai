package com.vexor.api.sse;

import com.vexor.domain.entity.PipelineTelemetryEvent;
import com.vexor.domain.model.ReviewStage;
import com.vexor.domain.service.TelemetryBroadcastListener;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Streams real-time stage transitions and stage latencies to connected React workbench clients via SSE.
 */
@Component
public class PipelineSseBroadcaster implements TelemetryBroadcastListener {

    public record TelemetryEventPayload(
            UUID reviewId,
            ReviewStage previousStage,
            ReviewStage newStage,
            long latencyMs,
            String message,
            Instant timestamp
    ) {}

    private final List<SseEmitter> globalEmitters = new CopyOnWriteArrayList<>();
    private final java.util.concurrent.ConcurrentHashMap<UUID, List<SseEmitter>> reviewEmitters =
            new java.util.concurrent.ConcurrentHashMap<>();

    public SseEmitter subscribeAll() {
        SseEmitter emitter = new SseEmitter(0L);
        globalEmitters.add(emitter);
        emitter.onCompletion(() -> globalEmitters.remove(emitter));
        emitter.onTimeout(() -> globalEmitters.remove(emitter));
        emitter.onError(e -> globalEmitters.remove(emitter));
        return emitter;
    }

    public SseEmitter subscribeReview(UUID reviewId) {
        SseEmitter emitter = new SseEmitter(0L);
        List<SseEmitter> list = reviewEmitters.computeIfAbsent(reviewId, id -> new CopyOnWriteArrayList<>());
        list.add(emitter);
        emitter.onCompletion(() -> list.remove(emitter));
        emitter.onTimeout(() -> list.remove(emitter));
        emitter.onError(e -> list.remove(emitter));
        return emitter;
    }

    @Override
    public void onStageTransition(PipelineTelemetryEvent event) {
        UUID reviewId = event.getPrReview().getId();
        TelemetryEventPayload payload = new TelemetryEventPayload(
                reviewId,
                event.getPreviousStage(),
                event.getNewStage(),
                event.getLatencyMs(),
                event.getMessage(),
                event.getCreatedAt()
        );
        sendToAll(globalEmitters, payload);
        List<SseEmitter> perReview = reviewEmitters.get(reviewId);
        if (perReview != null) {
            sendToAll(perReview, payload);
        }
    }

    private static void sendToAll(List<SseEmitter> emitters, TelemetryEventPayload payload) {
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event()
                        .name("pipeline-stage")
                        .data(payload));
            } catch (IOException ex) {
                emitters.remove(emitter);
            }
        }
    }
}
