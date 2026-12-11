package com.qamanager.member;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TeamMemberRepository extends JpaRepository<TeamMember, Long> {

    /** 활성 멤버 username 조회 (로그인 등). 소프트 삭제된 멤버는 제외. */
    Optional<TeamMember> findByUsernameAndDeletedAtIsNull(String username);

    /** 활성 멤버 단건 조회. 인증/멤버 목록/관리에서 사용. */
    Optional<TeamMember> findByIdAndDeletedAtIsNull(Long id);

    /** 활성 멤버 전체 목록. */
    List<TeamMember> findAllByDeletedAtIsNull();

    /** 이름으로 활성 멤버 찾기 — 담당자 id 가 없는 옛 이력(V25 이전)을 되돌릴 때만 쓴다. 동명이인이면 여러 건. */
    List<TeamMember> findAllByNameAndDeletedAtIsNull(String name);

    /** username 중복 검사용. unique 인덱스가 deleted 까지 포함하므로 모든 row 대상. */
    boolean existsByUsername(String username);

    /** email 로 활성 멤버 조회 (Teams 알림 매핑 검증용). */
    Optional<TeamMember> findByEmailAndDeletedAtIsNull(String email);

    /** AAD Object ID 로 활성 멤버 조회 (Bot 설치 이벤트에서 conversation 캐싱용). */
    Optional<TeamMember> findByTeamsUserIdAndDeletedAtIsNull(String teamsUserId);

    /** 활성 관리자 존재 여부 (초기 관리자 부트스트랩 판정). */
    boolean existsByAccountRoleAndDeletedAtIsNull(AccountRole accountRole);

    /** 소프트 삭제 포함 username 조회 (초기 관리자 부트스트랩이 기존 row 를 재사용할 때). */
    Optional<TeamMember> findByUsername(String username);
}
