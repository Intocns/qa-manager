package com.qamanager.projectupdate;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface UpdatePinRepository extends JpaRepository<UpdatePin, UpdatePin.Key> {

    @Query("""
        select p.updateId from UpdatePin p, ProjectUpdate u
        where u.id = p.updateId and u.project.id = :projectId and p.memberId = :memberId
        """)
    List<Long> findPinnedIds(Long projectId, Long memberId);

    void deleteByMemberId(Long memberId);
}
