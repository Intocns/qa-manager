package com.qamanager.release;

import com.qamanager.common.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "patch_note")
public class PatchNote extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "content", columnDefinition = "TEXT")
    private String content;

    @Column(name = "build_number")
    private Long buildNumber;

    protected PatchNote() {}

    public PatchNote(String title, String content, Long buildNumber) {
        this.title = title;
        this.content = content;
        this.buildNumber = buildNumber;
    }

    public void update(String title, String content, Long buildNumber) {
        this.title = title;
        this.content = content;
        this.buildNumber = buildNumber;
    }

    public Long getId() { return id; }
    public String getTitle() { return title; }
    public String getContent() { return content; }
    public Long getBuildNumber() { return buildNumber; }
}
