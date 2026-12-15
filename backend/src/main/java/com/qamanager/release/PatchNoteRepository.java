package com.qamanager.release;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PatchNoteRepository extends JpaRepository<PatchNote, Long> {
    List<PatchNote> findAllByOrderByCreatedAtDescIdDesc();
}
