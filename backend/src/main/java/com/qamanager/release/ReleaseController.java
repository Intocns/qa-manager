package com.qamanager.release;

import com.qamanager.auth.CurrentUser;
import com.qamanager.common.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 빌드 버전 · 패치노트. 읽기는 로그인 사용자 전체, 쓰기는 관리자만. */
@RestController
@RequestMapping("/api")
public class ReleaseController {

    private final BuildInfoService buildInfo;
    private final PatchNoteRepository notes;

    public ReleaseController(BuildInfoService buildInfo, PatchNoteRepository notes) {
        this.buildInfo = buildInfo;
        this.notes = notes;
    }

    /** 지금 응답하는 백엔드의 빌드. 기록이 없으면(로컬 개발) 204. */
    @GetMapping("/build")
    public ResponseEntity<BuildInfoService.BuildDto> build() {
        return buildInfo.current().map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    @GetMapping("/patch-notes")
    @Transactional(readOnly = true)
    public List<Response> list() {
        return notes.findAllByOrderByCreatedAtDescIdDesc().stream().map(Response::from).toList();
    }

    @PostMapping("/patch-notes")
    @Transactional
    public Response create(@RequestBody @Valid Request req) {
        CurrentUser.requireAdmin();
        return Response.from(notes.save(new PatchNote(req.title(), req.content(), req.buildNumber())));
    }

    @PutMapping("/patch-notes/{id}")
    @Transactional
    public Response update(@PathVariable Long id, @RequestBody @Valid Request req) {
        CurrentUser.requireAdmin();
        PatchNote note = notes.findById(id).orElseThrow(() -> ApiException.notFound("패치노트를 찾을 수 없습니다. id=" + id));
        note.update(req.title(), req.content(), req.buildNumber());
        return Response.from(note);
    }

    @DeleteMapping("/patch-notes/{id}")
    @Transactional
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        CurrentUser.requireAdmin();
        notes.deleteById(id);
        return ResponseEntity.noContent().build();
    }

    public record Request(
        @NotBlank @Size(max = 200) String title,
        @Size(max = 20000) String content,
        @Positive Long buildNumber
    ) {}

    public record Response(Long id, String title, String content, Long buildNumber, String createdAt, String updatedAt) {
        static Response from(PatchNote n) {
            return new Response(n.getId(), n.getTitle(), n.getContent(), n.getBuildNumber(),
                n.getCreatedAt() != null ? n.getCreatedAt().toString() : null,
                n.getUpdatedAt() != null ? n.getUpdatedAt().toString() : null);
        }
    }
}
