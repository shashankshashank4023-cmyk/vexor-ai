package com.vexor.domain.repository;

import com.vexor.domain.entity.TransactionalOutboxEvent;
import com.vexor.domain.model.OutboxStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface TransactionalOutboxRepository extends JpaRepository<TransactionalOutboxEvent, UUID> {

    @Query("""
            SELECT e FROM TransactionalOutboxEvent e
            WHERE e.status = com.vexor.domain.model.OutboxStatus.PENDING
              AND e.nextAttemptAt <= :now
            ORDER BY e.createdAt ASC
            """)
    List<TransactionalOutboxEvent> findDuePendingEvents(@Param("now") Instant now, Pageable pageable);

    @Modifying
    @Query("""
            UPDATE TransactionalOutboxEvent e
            SET e.status = com.vexor.domain.model.OutboxStatus.CANCELLED,
                e.processedAt = :now
            WHERE e.aggregateId = :aggregateId
              AND e.status = com.vexor.domain.model.OutboxStatus.PENDING
            """)
    int cancelPendingForAggregate(@Param("aggregateId") UUID aggregateId, @Param("now") Instant now);

    long countByStatus(OutboxStatus status);
}
