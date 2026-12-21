package com.qamanager.projectupdate;

import com.qamanager.auth.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class ProjectUpdateController {

    private final ProjectUpdateService updateService;
    private final UpdateDuplicateService duplicateService;
    private final UpdatePinService pinService;

    public ProjectUpdateController(ProjectUpdateService updateService, UpdateDuplicateService duplicateService,
                                   UpdatePinService pinService) {
        this.updateService = updateService;
        this.duplicateService = duplicateService;
        this.pinService = pinService;
    }

    /** 내가 상단에 고정한 업데이트 id */
    @GetMapping("/projects/{projectId}/updates/pins")
    public List<Long> pins(@PathVariable Long projectId) {
        return pinService.pinnedIds(projectId, CurrentUser.getIdOrThrow());
    }

    @PostMapping("/updates/{id}/pin")
    public Map<String, Boolean> togglePin(@PathVariable Long id) {
        return Map.of("pinned", pinService.toggle(id, CurrentUser.getIdOrThrow()));
    }

    @PostMapping("/updates/{id}/duplicate")
    public ResponseEntity<UpdateDto.Response> duplicate(@PathVariable Long id,
                                                        @RequestBody @Valid UpdateDto.DuplicateRequest req) {
        UpdateDto.Response created = duplicateService.duplicate(id, req, CurrentUser.getIdOrThrow());
        return ResponseEntity.created(URI.create("/api/updates/" + created.id())).body(created);
    }

    @GetMapping("/projects/{projectId}/updates")
    public List<UpdateDto.Response> list(@PathVariable Long projectId) {
        return updateService.listByProject(projectId);
    }

    @GetMapping("/updates")
    public List<UpdateDto.Response> listAll() {
        return updateService.listAll();
    }

    @PostMapping("/projects/{projectId}/updates")
    public ResponseEntity<UpdateDto.Response> create(@PathVariable Long projectId,
                                                     @RequestBody @Valid UpdateDto.CreateRequest req) {
        UpdateDto.Response created = updateService.create(projectId, req);
        return ResponseEntity.created(URI.create("/api/updates/" + created.id())).body(created);
    }

    @PutMapping("/projects/{projectId}/updates/order")
    public List<UpdateDto.Response> reorder(@PathVariable Long projectId,
                                            @RequestBody @Valid UpdateDto.ReorderRequest req) {
        return updateService.reorder(projectId, req);
    }

    @GetMapping("/updates/{id}")
    public UpdateDto.Response get(@PathVariable Long id) {
        return updateService.get(id);
    }

    @PatchMapping("/updates/{id}")
    public UpdateDto.Response update(@PathVariable Long id, @RequestBody @Valid UpdateDto.UpdateRequest req) {
        return updateService.update(id, req);
    }

    @DeleteMapping("/updates/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        updateService.delete(id);
        return ResponseEntity.noContent().build();
    }
}
