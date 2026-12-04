package com.vexor.analysis.service;

import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * In-flight cancellation fence for force-push ({@code synchronize}) events.
 * Prevents stale worker threads from committing outdated findings when a newer {@code head_sha} arrives.
 */
@Component
public class ForcePushFenceCoordinator {

    private final ConcurrentHashMap<UUID, AtomicBoolean> cancellationFlags = new ConcurrentHashMap<>();

    public void register(UUID reviewId) {
        cancellationFlags.put(reviewId, new AtomicBoolean(false));
    }

    public void cancel(UUID reviewId) {
        cancellationFlags.computeIfAbsent(reviewId, id -> new AtomicBoolean(true)).set(true);
    }

    public boolean isCancelled(UUID reviewId) {
        AtomicBoolean flag = cancellationFlags.get(reviewId);
        return flag != null && flag.get();
    }

    public void clear(UUID reviewId) {
        cancellationFlags.remove(reviewId);
    }
}
