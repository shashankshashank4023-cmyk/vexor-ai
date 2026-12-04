package com.vexor.api.service;

import com.vexor.analysis.service.HybridPrAnalysisPipeline;
import com.vexor.domain.entity.TransactionalOutboxEvent;
import com.vexor.domain.model.OutboxStatus;
import com.vexor.domain.repository.TransactionalOutboxRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Polls the PostgreSQL {@code transactional_outbox} table and dispatches pending
 * PR analysis jobs onto Java 21 Virtual Threads.
 */
@Service
public class OutboxRelayScheduler {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelayScheduler.class);

    private final TransactionalOutboxRepository outboxRepository;
    private final HybridPrAnalysisPipeline pipeline;
    private final ExecutorService virtualExecutor = Executors.newVirtualThreadPerTaskExecutor();

    public OutboxRelayScheduler(
            TransactionalOutboxRepository outboxRepository,
            HybridPrAnalysisPipeline pipeline
    ) {
        this.outboxRepository = outboxRepository;
        this.pipeline = pipeline;
    }

    @Scheduled(fixedDelay = 250)
    @Transactional
    public void relayPendingEvents() {
        List<TransactionalOutboxEvent> due = outboxRepository.findDuePendingEvents(
                Instant.now(),
                PageRequest.of(0, 20)
        );
        for (TransactionalOutboxEvent event : due) {
            event.incrementAttempts();
            event.setStatus(OutboxStatus.DISPATCHED);
            event.setProcessedAt(Instant.now());
            outboxRepository.save(event);

            virtualExecutor.submit(() -> {
                try {
                    pipeline.execute(event.getAggregateId(), event.getHeadSha());
                } catch (Exception ex) {
                    log.error("Virtual thread execution error for outbox {}: {}",
                            event.getId(), ex.getMessage(), ex);
                }
            });
        }
    }

    @PreDestroy
    void shutdown() {
        virtualExecutor.close();
    }
}
