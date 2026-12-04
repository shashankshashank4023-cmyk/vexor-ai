package com.vexor.domain.repository;

import com.vexor.domain.entity.SecurityKnowledgeEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SecurityKnowledgeBaseRepository extends JpaRepository<SecurityKnowledgeEntry, UUID> {

    Optional<SecurityKnowledgeEntry> findByCweId(String cweId);

    @Query(value = """
            SELECT *
            FROM security_knowledge_base
            WHERE embedding IS NOT NULL
            ORDER BY embedding <=> CAST(:queryVector AS vector)
            LIMIT :limit
            """, nativeQuery = true)
    List<SecurityKnowledgeEntry> findTopRelevant(
            @Param("queryVector") String queryVector,
            @Param("limit") int limit
    );
}
