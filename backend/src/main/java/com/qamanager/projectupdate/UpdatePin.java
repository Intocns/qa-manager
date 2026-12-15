package com.qamanager.projectupdate;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.io.Serializable;
import java.time.LocalDateTime;

/** 업데이트 상단 고정 (사람마다 따로) */
@Entity
@Table(name = "project_update_pin")
@IdClass(UpdatePin.Key.class)
@EntityListeners(AuditingEntityListener.class)
public class UpdatePin {

    public record Key(Long updateId, Long memberId) implements Serializable {}

    @Id
    @Column(name = "update_id")
    private Long updateId;

    @Id
    @Column(name = "member_id")
    private Long memberId;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected UpdatePin() {}

    public UpdatePin(Long updateId, Long memberId) {
        this.updateId = updateId;
        this.memberId = memberId;
    }

    public Long getUpdateId() { return updateId; }
    public Long getMemberId() { return memberId; }
}
