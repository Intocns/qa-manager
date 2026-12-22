package com.qamanager.qa.item;

import com.qamanager.common.ApiException;
import com.qamanager.integration.github.QaGithubIssueRepository;
import com.qamanager.member.TeamMember;
import com.qamanager.member.TeamMemberRepository;
import com.qamanager.projectupdate.ProjectUpdate;
import com.qamanager.projectupdate.ProjectUpdateRepository;
import com.qamanager.qa.shared.QaPriority;
import com.qamanager.qa.shared.QaStatus;
import com.qamanager.projectupdate.UpdateStatus;
import com.qamanager.testing.TestCaseRepository;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
public class QaItemService {

    private final QaItemRepository qaRepository;
    private final QaHistoryRepository historyRepository;
    private final ProjectUpdateRepository updateRepository;
    private final TeamMemberRepository memberRepository;
    private final QaGithubIssueRepository githubIssueRepository;
    private final TestCaseRepository testCaseRepository;
    private final ApplicationEventPublisher events;

    public QaItemService(QaItemRepository qaRepository,
                         QaHistoryRepository historyRepository,
                         ProjectUpdateRepository updateRepository,
                         TeamMemberRepository memberRepository,
                         QaGithubIssueRepository githubIssueRepository,
                         TestCaseRepository testCaseRepository,
                         ApplicationEventPublisher events) {
        this.qaRepository = qaRepository;
        this.historyRepository = historyRepository;
        this.updateRepository = updateRepository;
        this.memberRepository = memberRepository;
        this.githubIssueRepository = githubIssueRepository;
        this.testCaseRepository = testCaseRepository;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public List<QaDto.Response> list(Long projectId, Long updateId, String status, String priority,
                                     Long assigneeId, Long testerId, Long testCaseId) {
        Specification<QaItem> spec = filterSpec(projectId, updateId, status, priority, assigneeId, testerId);
        if (testCaseId != null) spec = spec.and((root, q, cb) -> cb.equal(root.get("testCaseId"), testCaseId));
        spec = spec.and((root, q, cb) -> {
                q.orderBy(cb.desc(root.get("createdAt")));
                return cb.conjunction();
            });
        return qaRepository.findAll(spec).stream().map(QaDto.Response::from).toList();
    }

    @Transactional(readOnly = true)
    public QaDto.PageResponse page(Long projectId, Long updateId, String status, String priority,
                                   Long assigneeId, Long testerId, int page, int size) {
        return page(projectId, updateId, status, priority, assigneeId, testerId, null, null, false, page, size);
    }

    /**
     * 페이징 목록 — 검색·필터를 모두 서버에서 건 뒤 자른다 (화면에서 거르면 다른 페이지의 결과가 안 보인다).
     * text: 제목·설명·테스터·담당자 이름 부분 일치 / mineOf: 이 멤버가 테스터·담당자인 QA / hideReleased: 배포완료 업데이트 제외
     */
    @Transactional(readOnly = true)
    public QaDto.PageResponse page(Long projectId, Long updateId, String status, String priority,
                                   Long assigneeId, Long testerId, String text, Long mineOf, boolean hideReleased,
                                   int page, int size) {
        Specification<QaItem> spec = filterSpec(projectId, updateId, status, priority, assigneeId, testerId);
        if (text != null && !text.isBlank()) spec = spec.and(textSpec(text.trim()));
        if (mineOf != null) spec = spec.and(mineSpec(mineOf));
        if (hideReleased) {
            spec = spec.and((root, q, cb) -> cb.notEqual(root.get("projectUpdate").get("status"), UpdateStatus.RELEASED.getCode()));
        }
        Page<QaItem> result = qaRepository.findAll(spec,
            PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt")));
        return new QaDto.PageResponse(
            result.getContent().stream().map(QaDto.Response::from).toList(),
            result.getNumber(), result.getSize(),
            result.getTotalElements(), result.getTotalPages());
    }

    /** page 와 같은 필터에 "memberId 가 테스터이거나 담당자(1·2)" 조건을 AND 로 더한 목록. (MCP search_qa mine=true) */
    @Transactional(readOnly = true)
    public QaDto.PageResponse pageMine(Long projectId, Long updateId, String status, String priority,
                                       Long memberId, int page, int size) {
        Page<QaItem> result = qaRepository.findAll(
            filterSpec(projectId, updateId, status, priority, null, null).and(mineSpec(memberId)),
            PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt")));
        return new QaDto.PageResponse(
            result.getContent().stream().map(QaDto.Response::from).toList(),
            result.getNumber(), result.getSize(),
            result.getTotalElements(), result.getTotalPages());
    }

    /** 대시보드 수치 집계. memberId 지정 시 해당 멤버가 테스터/담당자인 QA 만 집계한다. */
    @Transactional(readOnly = true)
    public QaDto.DashboardStats dashboardStats(Long memberId) {
        long total = 0;
        long critical = 0;
        Map<String, Long> byStatus = new HashMap<>();
        Map<Long, long[]> byProject = new LinkedHashMap<>(); // projectId -> [count, resolved, needsFix]
        for (Object[] row : qaRepository.dashboardRows(memberId)) {
            Long projectId = (Long) row[0];
            String status = (String) row[1];
            String priority = (String) row[2];
            long cnt = (Long) row[3];
            total += cnt;
            byStatus.merge(status, cnt, Long::sum);
            if (QaPriority.CRITICAL.getCode().equals(priority)) critical += cnt;
            long[] p = byProject.computeIfAbsent(projectId, k -> new long[3]);
            p[0] += cnt;
            if (QaStatus.FIX_DONE.getCode().equals(status) || QaStatus.CLOSED_CODES.contains(status)) {
                p[1] += cnt;
            }
            if (QaStatus.NEEDS_FIX.getCode().equals(status)) {
                p[2] += cnt;
            }
        }
        return new QaDto.DashboardStats(
            total,
            byStatus.getOrDefault(QaStatus.NEEDS_FIX.getCode(), 0L),
            byStatus.getOrDefault(QaStatus.IN_PROGRESS.getCode(), 0L),
            byStatus.getOrDefault(QaStatus.FIX_DONE.getCode(), 0L),
            byStatus.getOrDefault(QaStatus.CONFIRMED.getCode(), 0L),
            byStatus.getOrDefault(QaStatus.ON_HOLD.getCode(), 0L),
            byStatus.getOrDefault(QaStatus.NEEDS_RECHECK.getCode(), 0L),
            byStatus.getOrDefault(QaStatus.NOT_APPLICABLE.getCode(), 0L),
            critical,
            byProject.entrySet().stream()
                .map(e -> new QaDto.ProjectSummary(e.getKey(), e.getValue()[0], e.getValue()[1], e.getValue()[2]))
                .toList());
    }

    private static Specification<QaItem> mineSpec(Long memberId) {
        return (root, q, cb) -> cb.or(
            cb.equal(root.get("tester").get("id"), memberId),
            cb.equal(root.get("assignee1").get("id"), memberId),
            cb.equal(root.get("assignee2").get("id"), memberId)
        );
    }

    /** 제목·설명·테스터·담당자1·2 이름 부분 일치 (대소문자 무시). 사람이 비어 있는 QA 도 빠지지 않게 LEFT JOIN. */
    private static Specification<QaItem> textSpec(String text) {
        String pattern = "%" + text.toLowerCase()
            .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        return (root, q, cb) -> cb.or(
            cb.like(cb.lower(root.get("title")), pattern, '\\'),
            cb.like(cb.lower(root.get("description")), pattern, '\\'),
            cb.like(cb.lower(root.join("tester", JoinType.LEFT).get("name")), pattern, '\\'),
            cb.like(cb.lower(root.join("assignee1", JoinType.LEFT).get("name")), pattern, '\\'),
            cb.like(cb.lower(root.join("assignee2", JoinType.LEFT).get("name")), pattern, '\\')
        );
    }

    private Specification<QaItem> filterSpec(Long projectId, Long updateId, String status, String priority,
                                             Long assigneeId, Long testerId) {
        Specification<QaItem> spec = Specification.unrestricted();
        if (projectId != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("projectUpdate").get("project").get("id"), projectId));
        }
        if (updateId != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("projectUpdate").get("id"), updateId));
        }
        if (status != null) {
            String code = QaStatus.valueOf(status.toUpperCase()).getCode();
            spec = spec.and((root, q, cb) -> cb.equal(root.get("status"), code));
        }
        if (priority != null) {
            String code = QaPriority.valueOf(priority.toUpperCase()).getCode();
            spec = spec.and((root, q, cb) -> cb.equal(root.get("priority"), code));
        }
        if (assigneeId != null) {
            // assignee1 또는 assignee2 슬롯 어디에 있어도 매칭
            spec = spec.and((root, q, cb) -> cb.or(
                cb.equal(root.get("assignee1").get("id"), assigneeId),
                cb.equal(root.get("assignee2").get("id"), assigneeId)
            ));
        }
        if (testerId != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("tester").get("id"), testerId));
        }
        return spec;
    }

    @Transactional(readOnly = true)
    public QaDto.Response get(Long id) {
        return detail(findOrThrow(id));
    }

    @Transactional
    public QaDto.Response create(QaDto.CreateRequest req, Long currentMemberId) {
        ProjectUpdate update = updateRepository.findById(req.updateId())
            .orElseThrow(() -> ApiException.notFound("업데이트를 찾을 수 없습니다. id=" + req.updateId()));

        // tester: 명시 안 하면 현재 로그인 사용자 자동
        Long testerId = req.testerId() != null ? req.testerId() : currentMemberId;
        TeamMember tester = resolveMemberOrThrow(testerId);
        TeamMember assignee1 = resolveMemberOptional(req.assignee1Id());
        TeamMember assignee2 = resolveMemberOptional(req.assignee2Id());

        QaItem item = new QaItem(update, req.title(), req.description(), req.category(),
            req.status(), tester, assignee1, assignee2, req.priority());
        item.replaceImages(req.images());
        if (req.testCaseId() != null) {
            if (!testCaseRepository.existsById(req.testCaseId())) {
                throw ApiException.notFound("테스트 케이스를 찾을 수 없습니다. id=" + req.testCaseId());
            }
            item.setTestCaseId(req.testCaseId());
        }
        QaItem saved = qaRepository.save(item);

        events.publishEvent(new QaCreatedEvent(saved.getId(), update.getProject().getId(),
            saved.getTitle(), currentMemberId,
            tester == null ? null : tester.getId(),
            assignee1 == null ? null : assignee1.getId(),
            assignee2 == null ? null : assignee2.getId(),
            Boolean.TRUE.equals(req.createGithubIssue()),
            req.githubRepoOwner(), req.githubRepoName()));
        return QaDto.Response.from(saved);
    }

    @Transactional
    public QaDto.Response update(Long id, QaDto.UpdateRequest req, Long currentMemberId) {
        QaItem q = findOrThrow(id);
        TeamMember changedBy = memberRepository.findByIdAndDeletedAtIsNull(currentMemberId).orElse(null);
        List<QaHistory> diffs = applyChanges(q, req, changedBy, currentMemberId);
        if (!diffs.isEmpty()) historyRepository.saveAll(diffs);
        return detail(q);
    }

    /** req 의 변경을 q 에 적용하고(알림 이벤트 포함) 이력 목록을 돌려준다. 이력 저장은 호출자가 정한다. */
    private List<QaHistory> applyChanges(QaItem q, QaDto.UpdateRequest req, TeamMember changedBy, Long currentMemberId) {
        List<QaHistory> diffs = new ArrayList<>();

        // 다른 업데이트(버전)로 이동. 이력엔 버전 문자열을 남긴다.
        if (req.updateId() != null && !req.updateId().equals(q.getProjectUpdate().getId())) {
            ProjectUpdate target = updateRepository.findById(req.updateId())
                .orElseThrow(() -> ApiException.notFound("업데이트를 찾을 수 없습니다. id=" + req.updateId()));
            diffs.add(new QaHistory(q, "update", q.getProjectUpdate().getVersion(), target.getVersion(), changedBy,
                q.getProjectUpdate().getId(), target.getId()));
            q.setProjectUpdate(target);
        }

        if (req.title() != null && !req.title().equals(q.getTitle())) {
            diffs.add(new QaHistory(q, "title", q.getTitle(), req.title(), changedBy));
            q.setTitle(req.title());
        }
        if (req.description() != null && !Objects.equals(req.description(), q.getDescription())) {
            diffs.add(new QaHistory(q, "description", truncate(q.getDescription()), truncate(req.description()), changedBy));
            q.setDescription(req.description());
        }
        if (req.category() != null && !Objects.equals(req.category(), q.getCategory())) {
            diffs.add(new QaHistory(q, "category", q.getCategory(), req.category(), changedBy));
            q.setCategory(req.category());
        }
        if (req.status() != null && req.status() != q.getStatus()) {
            diffs.add(new QaHistory(q, "status", q.getStatus().getCode(), req.status().getCode(), changedBy));
            q.setStatus(req.status());
            events.publishEvent(new QaStatusChangedEvent(q.getId(), q.getProjectUpdate().getProject().getId(),
                q.getTitle(), q.getStatus().getCode(), currentMemberId,
                q.getTester() == null ? null : q.getTester().getId(),
                q.getAssignee1() == null ? null : q.getAssignee1().getId(),
                q.getAssignee2() == null ? null : q.getAssignee2().getId()));
        }
        if (req.priority() != null && req.priority() != q.getPriority()) {
            diffs.add(new QaHistory(q, "priority", q.getPriority().getCode(), req.priority().getCode(), changedBy));
            q.setPriority(req.priority());
        }

        // tester / assignee1 / assignee2 — 각 슬롯 독립 처리.
        // tester 도 배정 시 알림을 보낸다 (assignee 와 동일). 이전엔 notify=false 라 테스터만 알림 누락됐음.
        handleMemberSlot(q, "tester", q.getTester(), req.testerId(), req.clearTester(),
            diffs, changedBy, q::setTester, currentMemberId, /*notify=*/true);
        handleMemberSlot(q, "assignee1", q.getAssignee1(), req.assignee1Id(), req.clearAssignee1(),
            diffs, changedBy, q::setAssignee1, currentMemberId, /*notify=*/true);
        handleMemberSlot(q, "assignee2", q.getAssignee2(), req.assignee2Id(), req.clearAssignee2(),
            diffs, changedBy, q::setAssignee2, currentMemberId, /*notify=*/true);

        if (req.images() != null) {
            List<String> oldUrls = q.getImages().stream().map(QaItemImage::getImageUrl).toList();
            List<String> newUrls = req.images();
            Set<String> oldSet = new HashSet<>(oldUrls);
            Set<String> newSet = new HashSet<>(newUrls);
            for (String url : oldUrls) {
                if (!newSet.contains(url)) {
                    diffs.add(new QaHistory(q, "image_removed", truncate(url), null, changedBy));
                }
            }
            for (String url : newUrls) {
                if (!oldSet.contains(url)) {
                    diffs.add(new QaHistory(q, "image_added", null, truncate(url), changedBy));
                }
            }
            q.replaceImages(req.images());
        }
        return diffs;
    }

    private interface MemberSetter { void set(TeamMember m); }

    private void handleMemberSlot(QaItem q, String fieldName, TeamMember current,
                                  Long newId, Boolean clear,
                                  List<QaHistory> diffs, TeamMember changedBy,
                                  MemberSetter setter, Long actorMemberId, boolean notify) {
        if (Boolean.TRUE.equals(clear)) {
            if (current != null) {
                diffs.add(new QaHistory(q, fieldName, current.getName(), null, changedBy, current.getId(), null));
                setter.set(null);
            }
            return;
        }
        if (newId == null) return; // 변경 없음
        Long currentId = current == null ? null : current.getId();
        if (Objects.equals(currentId, newId)) return;

        TeamMember next = resolveMemberOrThrow(newId);
        diffs.add(new QaHistory(q, fieldName,
            current == null ? null : current.getName(),
            next.getName(), changedBy, currentId, next.getId()));
        setter.set(next);
        if (notify) {
            events.publishEvent(new QaAssigneeChangedEvent(
                q.getId(), q.getProjectUpdate().getProject().getId(),
                q.getTitle(), actorMemberId, next.getId()
            ));
        }
    }

    @Transactional
    public void delete(Long id) {
        if (!qaRepository.existsById(id)) {
            throw ApiException.notFound("QA 항목을 찾을 수 없습니다. id=" + id);
        }
        qaRepository.deleteById(id);
    }

    @Transactional(readOnly = true)
    public List<QaDto.HistoryResponse> history(Long qaItemId, Long currentMemberId) {
        QaItem q = findOrThrow(qaItemId);
        return historyRepository.findAllByQaItemIdOrderByChangedAtDesc(qaItemId).stream()
            .map(h -> QaDto.HistoryResponse.from(h, isOwnPending(h, currentMemberId) && revertRequest(h, q) != null))
            .toList();
    }

    /**
     * 변경 이력 한 건을 되돌린다. 값을 이전으로 돌리고 원래 이력에 reverted_at 만 기록한다
     * (반대 방향의 새 이력은 남기지 않는다). 알림 이벤트는 일반 수정과 같이 발행된다.
     */
    @Transactional
    public QaDto.Response revert(Long qaItemId, Long historyId, Long currentMemberId) {
        QaHistory h = historyRepository.findById(historyId)
            .filter(x -> x.getQaItem().getId().equals(qaItemId))
            .orElseThrow(() -> ApiException.notFound("변경 이력을 찾을 수 없습니다. id=" + historyId));
        if (h.getChangedBy() == null || !h.getChangedBy().getId().equals(currentMemberId)) {
            throw ApiException.forbidden("본인이 한 변경만 되돌릴 수 있습니다.");
        }
        if (h.getRevertedAt() != null) throw ApiException.conflict("이미 되돌린 변경입니다.");
        QaItem q = h.getQaItem();
        QaDto.UpdateRequest req = revertRequest(h, q);
        if (req == null) throw ApiException.conflict("이후에 값이 바뀌었거나 되돌릴 수 없는 변경입니다.");

        TeamMember changedBy = memberRepository.findByIdAndDeletedAtIsNull(currentMemberId).orElse(null);
        applyChanges(q, req, changedBy, currentMemberId);
        h.markReverted(LocalDateTime.now());
        return detail(q);
    }

    private static boolean isOwnPending(QaHistory h, Long memberId) {
        return h.getRevertedAt() == null && h.getChangedBy() != null && h.getChangedBy().getId().equals(memberId);
    }

    /**
     * 이력 한 건을 되돌리는 수정 요청. 되돌릴 수 없으면 null.
     * - 그 뒤 값이 다시 바뀌었으면(현재 값 ≠ 이력의 새 값) 되돌리지 않는다.
     * - 이력 값은 500자에서 잘려 저장되므로(truncate) 잘렸을 수 있는 값은 되돌리지 않는다.
     * - 담당자·업데이트는 V25 이후 이력이면 id 로, 그 전 이력이면 이름·버전이 하나로 특정될 때만 되돌린다.
     * - 이미지 추가/삭제는 대상이 아니다.
     */
    private QaDto.UpdateRequest revertRequest(QaHistory h, QaItem q) {
        String before = h.getOldValue();
        String after = h.getNewValue();
        if (length(before) >= HISTORY_VALUE_MAX || length(after) >= HISTORY_VALUE_MAX) return null;
        return switch (h.getField()) {
            case "status" -> before != null && q.getStatus().getCode().equals(after)
                ? fields(null, null, null, null, QaStatus.from(before), null) : null;
            case "priority" -> before != null && q.getPriority().getCode().equals(after)
                ? fields(null, null, null, null, null, QaPriority.from(before)) : null;
            case "title" -> before != null && q.getTitle().equals(after)
                ? fields(null, before, null, null, null, null) : null;
            case "description" -> Objects.equals(orEmpty(q.getDescription()), orEmpty(after))
                ? fields(null, null, orEmpty(before), null, null, null) : null;
            case "category" -> Objects.equals(orEmpty(q.getCategory()), orEmpty(after))
                ? fields(null, null, null, orEmpty(before), null, null) : null;
            case "update" -> revertUpdate(h, q);
            case "tester" -> revertMember(h, "tester", q.getTester());
            case "assignee1" -> revertMember(h, "assignee1", q.getAssignee1());
            case "assignee2" -> revertMember(h, "assignee2", q.getAssignee2());
            default -> null;
        };
    }

    private QaDto.UpdateRequest revertUpdate(QaHistory h, QaItem q) {
        ProjectUpdate current = q.getProjectUpdate();
        if (h.getNewRefId() != null) {
            if (!current.getId().equals(h.getNewRefId()) || h.getOldRefId() == null
                || !updateRepository.existsById(h.getOldRefId())) return null;
            return fields(h.getOldRefId(), null, null, null, null, null);
        }
        if (!current.getVersion().equals(h.getNewValue())) return null;
        List<ProjectUpdate> match = updateRepository
            .findAllByProjectIdOrderBySortOrderAscCreatedAtDesc(current.getProject().getId()).stream()
            .filter(u -> u.getVersion().equals(h.getOldValue())).toList();
        return match.size() == 1 ? fields(match.get(0).getId(), null, null, null, null, null) : null;
    }

    private QaDto.UpdateRequest revertMember(QaHistory h, String slot, TeamMember current) {
        Long targetId;
        if (h.getOldRefId() != null || h.getNewRefId() != null) {
            if (!Objects.equals(current == null ? null : current.getId(), h.getNewRefId())) return null;
            targetId = h.getOldRefId();
            if (targetId != null && memberRepository.findByIdAndDeletedAtIsNull(targetId).isEmpty()) return null;
        } else {
            if (!Objects.equals(current == null ? null : current.getName(), h.getNewValue())) return null;
            if (h.getOldValue() == null) {
                targetId = null;
            } else {
                List<TeamMember> match = memberRepository.findAllByNameAndDeletedAtIsNull(h.getOldValue());
                if (match.size() != 1) return null;
                targetId = match.get(0).getId();
            }
        }
        boolean clear = targetId == null;
        return new QaDto.UpdateRequest(null, null, null, null, null,
            slot.equals("tester") ? targetId : null,
            slot.equals("assignee1") ? targetId : null,
            slot.equals("assignee2") ? targetId : null,
            null, null,
            clear && slot.equals("tester") ? Boolean.TRUE : null,
            clear && slot.equals("assignee1") ? Boolean.TRUE : null,
            clear && slot.equals("assignee2") ? Boolean.TRUE : null);
    }

    /** 담당자·이미지를 건드리지 않는 수정 요청. */
    private static QaDto.UpdateRequest fields(Long updateId, String title, String description, String category,
                                              QaStatus status, QaPriority priority) {
        return new QaDto.UpdateRequest(updateId, title, description, category, status,
            null, null, null, priority, null, null, null, null);
    }

    private static int length(String s) { return s == null ? 0 : s.length(); }
    private static String orEmpty(String s) { return s == null ? "" : s; }

    private QaItem findOrThrow(Long id) {
        return qaRepository.findById(id)
            .orElseThrow(() -> ApiException.notFound("QA 항목을 찾을 수 없습니다. id=" + id));
    }

    /** 단건 응답 — 목록과 달리 GitHub 이슈와 TC 요약까지 채운다. */
    private QaDto.Response detail(QaItem q) {
        QaDto.TestCaseSummary testCase = q.getTestCaseId() == null ? null : testCaseRepository.findById(q.getTestCaseId())
            .map(tc -> new QaDto.TestCaseSummary(tc.getId(), tc.getCode(), tc.getTitle()))
            .orElse(null);
        return QaDto.Response.from(q, githubIssueOf(q.getId()), testCase);
    }

    private QaDto.GithubIssue githubIssueOf(Long qaItemId) {
        return githubIssueRepository.findByQaItemId(qaItemId)
            .map(QaDto.GithubIssue::from)
            .orElse(null);
    }

    private TeamMember resolveMemberOptional(Long id) {
        if (id == null) return null;
        return resolveMemberOrThrow(id);
    }

    private TeamMember resolveMemberOrThrow(Long id) {
        return memberRepository.findByIdAndDeletedAtIsNull(id)
            .orElseThrow(() -> ApiException.notFound("멤버를 찾을 수 없습니다. id=" + id));
    }

    /** 이력 old_value/new_value 컬럼 길이. 넘는 값은 잘려 저장된다. */
    private static final int HISTORY_VALUE_MAX = 500;

    private String truncate(String s) {
        if (s == null) return null;
        return s.length() <= HISTORY_VALUE_MAX ? s : s.substring(0, HISTORY_VALUE_MAX);
    }

    /* ─────── 이벤트 (Notification / GitHub 연동 도메인에서 구독) ─────── */
    public record QaCreatedEvent(Long qaItemId, Long projectId, String title,
                                 Long actorMemberId,
                                 Long testerMemberId,
                                 Long assignee1MemberId,
                                 Long assignee2MemberId,
                                 boolean createGithubIssue,
                                 String githubRepoOwner,
                                 String githubRepoName) {}

    public record QaStatusChangedEvent(Long qaItemId, Long projectId, String title,
                                       String newStatus, Long actorMemberId,
                                       Long testerMemberId,
                                       Long assignee1MemberId,
                                       Long assignee2MemberId) {}

    /** 담당자(assignee1/2) 가 새로 지정/변경됐을 때만 발행. tester 변경은 발행 안 함. */
    public record QaAssigneeChangedEvent(Long qaItemId, Long projectId, String title,
                                         Long actorMemberId, Long assigneeMemberId) {}
}
