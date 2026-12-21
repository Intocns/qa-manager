package com.qamanager.projectupdate;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public class UpdateDto {

    public record Response(
        Long id,
        Long projectId,
        String version,
        String title,
        String description,
        String status,
        String createdAt,
        String updatedAt
    ) {
        public static Response from(ProjectUpdate u) {
            return new Response(
                u.getId(),
                u.getProject().getId(),
                u.getVersion(),
                u.getTitle(),
                u.getDescription(),
                u.getStatus().getCode(),
                u.getCreatedAt() != null ? u.getCreatedAt().toString() : null,
                u.getUpdatedAt() != null ? u.getUpdatedAt().toString() : null
            );
        }
    }

    public record CreateRequest(
        @NotBlank @Size(max = 50) String version,
        @NotBlank @Size(max = 200) String title,
        @Size(max = 4000) String description,
        @NotNull UpdateStatus status
    ) {}

    public record UpdateRequest(
        @Size(max = 50) String version,
        @Size(max = 200) String title,
        @Size(max = 4000) String description,
        UpdateStatus status
    ) {}

    /**
     * 업데이트 복제. 테스트 런(실행 항목)은 항상 함께 복제한다.
     * moveQaItems: 확인완료가 아닌 QA 를 새 업데이트로 이관 (복제하지 않는다 — 번호·코멘트·이력이 그대로 따라간다).
     * copyTestResults: 실행 결과(결과·메모·QA 링크·종료 여부)도 그대로 복제. false 면 모두 대기 상태로 시작.
     */
    public record DuplicateRequest(
        @NotBlank @Size(max = 50) String version,
        @NotBlank @Size(max = 200) String title,
        @Size(max = 4000) String description,
        boolean moveQaItems,
        boolean copyTestResults
    ) {}

    /** 프로젝트의 전체 업데이트 ID를 노출 순서(위→아래)대로 담아야 한다. */
    public record ReorderRequest(
        @NotEmpty List<Long> updateIds
    ) {}
}
