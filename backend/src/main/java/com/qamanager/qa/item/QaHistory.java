package com.qamanager.qa.item;

import com.qamanager.member.TeamMember;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;

@Entity
@Table(name = "qa_history")
@EntityListeners(AuditingEntityListener.class)
public class QaHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "qa_item_id", nullable = false)
    private QaItem qaItem;

    @Column(name = "field", nullable = false, length = 50)
    private String field;

    @Column(name = "old_value", length = 500)
    private String oldValue;

    @Column(name = "new_value", length = 500)
    private String newValue;

    /** 담당자·업데이트 이력의 이전/새 대상 id (V25 이후 기록). 되돌릴 대상을 이름이 아닌 id 로 특정한다. */
    @Column(name = "old_ref_id")
    private Long oldRefId;

    @Column(name = "new_ref_id")
    private Long newRefId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "changed_by_id")
    private TeamMember changedBy;

    @CreatedDate
    @Column(name = "changed_at", nullable = false, updatable = false)
    private LocalDateTime changedAt;

    /** 되돌린 시각. 되돌린 이력은 삭제하지 않고 남겨 둔다. */
    @Column(name = "reverted_at")
    private LocalDateTime revertedAt;

    protected QaHistory() {}

    public QaHistory(QaItem qaItem, String field, String oldValue, String newValue, TeamMember changedBy) {
        this.qaItem = qaItem;
        this.field = field;
        this.oldValue = oldValue;
        this.newValue = newValue;
        this.changedBy = changedBy;
    }

    public QaHistory(QaItem qaItem, String field, String oldValue, String newValue, TeamMember changedBy,
                     Long oldRefId, Long newRefId) {
        this(qaItem, field, oldValue, newValue, changedBy);
        this.oldRefId = oldRefId;
        this.newRefId = newRefId;
    }

    public void markReverted(LocalDateTime at) { this.revertedAt = at; }

    public Long getId() { return id; }
    public QaItem getQaItem() { return qaItem; }
    public Long getOldRefId() { return oldRefId; }
    public Long getNewRefId() { return newRefId; }
    public LocalDateTime getRevertedAt() { return revertedAt; }
    public String getField() { return field; }
    public String getOldValue() { return oldValue; }
    public String getNewValue() { return newValue; }
    public TeamMember getChangedBy() { return changedBy; }
    public LocalDateTime getChangedAt() { return changedAt; }
}
