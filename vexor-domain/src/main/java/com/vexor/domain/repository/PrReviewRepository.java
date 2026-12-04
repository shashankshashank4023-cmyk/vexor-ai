package com.vexor.domain.repository;

import com.vexor.domain.entity.PrReview;
import com.vexor.domain.model.ReviewStage;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PrReviewRepository extends JpaRepository<PrReview, UUID> {

    Optional<PrReview> findByDeliveryId(String deliveryId);

    @EntityGraph(attributePaths = {"findings", "repository"})
    @Query("SELECT r FROM PrReview r WHERE r.id = :id")
    Optional<PrReview> findByIdWithDetails(@Param("id") UUID id);

    @EntityGraph(attributePaths = {"repository"})
    Page<PrReview> findAllByOrderByCreatedAtDesc(Pageable pageable);

    @EntityGraph(attributePaths = {"repository"})
    Page<PrReview> findByStatusOrderByCreatedAtDesc(ReviewStage status, Pageable pageable);

    @Query("""
            SELECT r FROM PrReview r
            WHERE r.repository.id = :repoId
              AND r.prNumber = :prNumber
              AND r.headSha <> :newHeadSha
              AND r.superseded = false
              AND r.status NOT IN (com.vexor.domain.model.ReviewStage.VERIFIED, com.vexor.domain.model.ReviewStage.FAILED)
            """)
    List<PrReview> findActiveInFlightForPr(
            @Param("repoId") UUID repoId,
            @Param("prNumber") int prNumber,
            @Param("newHeadSha") String newHeadSha
    );

    long countByStatus(ReviewStage status);

    @Query("SELECT COALESCE(AVG(r.securityScore), 0) FROM PrReview r WHERE r.securityScore IS NOT NULL AND r.superseded = false")
    double averageSecurityScore();
}
