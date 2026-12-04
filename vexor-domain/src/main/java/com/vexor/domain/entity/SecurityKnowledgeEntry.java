package com.vexor.domain.entity;

import com.vexor.domain.persistence.PgVectorType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Type;

import java.util.UUID;

@Entity
@Table(name = "security_knowledge_base")
public class SecurityKnowledgeEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "cwe_id", nullable = false, unique = true, length = 32)
    private String cweId;

    @Column(name = "owasp_category", nullable = false, length = 100)
    private String owaspCategory;

    @Column(name = "title", nullable = false, length = 255)
    private String title;

    @Column(name = "description", nullable = false, columnDefinition = "TEXT")
    private String description;

    @Column(name = "remediation_guidance", nullable = false, columnDefinition = "TEXT")
    private String remediationGuidance;

    @Type(PgVectorType.class)
    @Column(name = "embedding", columnDefinition = "vector(1536)")
    private float[] embedding;

    protected SecurityKnowledgeEntry() {}

    public SecurityKnowledgeEntry(
            String cweId,
            String owaspCategory,
            String title,
            String description,
            String remediationGuidance,
            float[] embedding
    ) {
        this.cweId = cweId;
        this.owaspCategory = owaspCategory;
        this.title = title;
        this.description = description;
        this.remediationGuidance = remediationGuidance;
        this.embedding = embedding;
    }

    public UUID getId() { return id; }
    public String getCweId() { return cweId; }
    public String getOwaspCategory() { return owaspCategory; }
    public void setOwaspCategory(String owaspCategory) { this.owaspCategory = owaspCategory; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getRemediationGuidance() { return remediationGuidance; }
    public void setRemediationGuidance(String remediationGuidance) { this.remediationGuidance = remediationGuidance; }
    public float[] getEmbedding() { return embedding; }
    public void setEmbedding(float[] embedding) { this.embedding = embedding; }
}
