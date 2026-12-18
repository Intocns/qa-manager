# 테스트 케이스 수정 이력 · 런 초기화 · 복제 옵션 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 업데이트 복제에서 확인완료 QA 를 뺄 수 있고, 복제한 런은 최신 TC 내용을 담으며, TC 수정이 이력으로 남고 진행 중 런의 해당 결과가 초기화된다.

**Architecture:** `TestingService.updateCase` 가 한 트랜잭션에서 (1) 수정 전후를 비교해 `test_case_history` 한 줄을 쓰고 (2) 종료되지 않은 런의 실행 항목을 잠가 스냅샷을 갱신 · 결과를 초기화한다. 복제는 `TestRunCopier` 한 곳에서 최신 TC 를 읽어 채운다. 프론트는 TC 상세 패널에 이력 구역을 추가하고 데모 API 가 같은 규칙을 흉내 낸다.

**Tech Stack:** Spring Boot 4 · JPA · Flyway · JUnit5/Mockito · Nuxt 4 · Tailwind · vue-i18n. Node 22.22.2.

**Spec:** `docs/superpowers/specs/2026-12-18-test-case-edit-history-design.md`

## Global Constraints

- 마이그레이션은 `V36__test_case_history.sql` (V34 · V35 는 다른 브랜치가 사용).
- 수행 내용 = 제목 · 사전 조건 · 테스트 데이터 · 스텝 (`TestingService.contentChanged` 와 같은 기준, 빈 값 = null).
- 그 밖의 항목 = `priority` `code` `categoryMid` `categorySub` `screenId` `requirementId`.
- 종료된 런(`closed_at` not null)은 어떤 경우에도 바꾸지 않는다. 초기화해도 QA 링크와 런 시나리오 상태는 유지.
- `excludeConfirmedQa` 를 안 보내는 기존 호출은 동작이 같다.
- 프론트: 대괄호 px · hex 금지(디자인 토큰), 문구는 ko/en i18n.
- 커밋: 한국어 conventional (`feat(testing): …`), 끝에 `Co-Authored-By: Claude Fable 5.2 <noreply@anthropic.com>`. `.claude/` · `docker-compose.dev.yml` 은 커밋하지 않는다. 푸시 · PR 은 하지 않는다.
- `main` 에는 PR #22 의 `branch_label` 이 없으므로 `resets_json` 에 `branchLabel` 은 넣지 않는다.

## Review Focus

1. 값이 같은 저장(같은 제목을 다시 보냄, `""` 로 이미 빈 값을 지움) → 이력도 초기화도 없어야 한다. (Task 3)
2. 스텝 JSON 이 의미는 같고 직렬화만 다른 경우 → `writeSteps` 를 거친 저장 문자열끼리 비교하므로 같은 입력은 같은 문자열. 요청 스텝이 저장본과 같으면 변경 아님. (Task 3)
3. TC 가 삭제된 런 항목 복제 → 옛 스냅샷 그대로, 결과 유지 옵션대로. (Task 2)
4. 같은 TC 가 한 진행 중 런에 OS 별로 여러 번, 그리고 종료된 런에도 있는 경우 → 진행 중 런 것만 전부 초기화. (Task 3)
5. `copyQaItems=false` + `excludeConfirmedQa=true` → 무시(QA 복제 없음, 오류 없음). (Task 1)

---

### Task 1: 업데이트 복제 — 확인완료 QA 제외 (백엔드 · MCP)

**Files:**
- Modify: `backend/src/main/java/com/qamanager/projectupdate/UpdateDto.java`, `UpdateDuplicateService.java`
- Modify: `backend/src/main/java/com/qamanager/mcp/tools/UpdateToolsConfig.java`
- Test: `backend/src/test/java/com/qamanager/projectupdate/UpdateDuplicateServiceTest.java` (+ `DuplicateRequest` 생성자를 쓰는 다른 테스트 보정)

**Interfaces:**
- Produces: `UpdateDto.DuplicateRequest(version, title, description, copyQaItems, copyTestResults, Boolean excludeConfirmedQa)` — 마지막 필드 null 허용. MCP 인자 `excludeConfirmedQa` (bool, 기본 false).

- [ ] 테스트: `확인완료_QA_제외를_켜면_확인완료_상태는_복제하지_않는다` — 원본 QA 2건(`confirmed`, `needs_fix`) → `qaRepository.save` 1번, 저장된 QA 상태 `needs_fix`. `QA_복제를_끄면_확인완료_제외는_무시된다` — save 0번, 예외 없음.
- [ ] 실패 확인: `cd backend && ./gradlew test --tests '*UpdateDuplicateServiceTest'`
- [ ] 구현: `copyQaItems(sourceId, target, boolean excludeConfirmed)` 에서 `QaStatus.CONFIRMED.getCode().equals(src.getStatus())` 면 건너뜀. MCP 도구 스키마 · 설명 · 인자 전달.
- [ ] 통과 확인 후 커밋 `feat(update): 업데이트 복제에서 확인완료 QA 제외 옵션`

### Task 2: 복제 시 최신 TC 내용

**Files:**
- Modify: `backend/src/main/java/com/qamanager/testing/TestRunCase.java`, `TestRunCopier.java`, `TestingService.java`, `projectupdate/UpdateDuplicateService.java`
- Test: `TestingServiceTest.java`, `UpdateDuplicateServiceTest.java`

**Interfaces:**
- Produces:
  - `TestRunCase.refreshSnapshot(TestCase source)` — code · 분류 · 화면/요구사항 ID · testData · title · precondition · stepsJson · priority 를 덮어쓴다. 생성자도 이것을 쓴다.
  - `TestRunCopier.copyItems(suiteRepo, caseRepo, sourceRunId, targetRunId, keepResults, qaIdMap, TestCaseRepository latestCases)` — `latestCases` 필수.
  - `TestingService.contentChanged(TestRunCase, TestCase)` 는 패키지 공개 static 그대로 재사용.

- [ ] 테스트(`TestingServiceTest`):
  - `런_복제는_최신_TC_내용을_담는다` — 원본 항목 스냅샷 제목 "케이스", 현재 TC 제목 "수정된 케이스" · priority "P0" → 복제본 제목 "수정된 케이스", priority "P0".
  - `결과를_유지한_런_복제에서_수행_내용이_바뀐_항목만_대기로_시작한다` — 항목 A(변경 없음, PASS) 는 PASS 유지; 항목 B(제목 변경, 정 FAIL+QA 55, 부 PASS) 는 result/mainResult `PENDING`, `hasSubRecord()` false, note · qaItemId · executedBy null; 항목 C(priority 만 변경, PASS) 는 PASS 유지 + priority 최신.
  - `삭제된_TC_는_옛_스냅샷으로_복제된다` — `findAllById` 가 빈 목록 → 제목 그대로, keepResults 면 결과 유지.
- [ ] 테스트(`UpdateDuplicateServiceTest`): `업데이트_복제의_런도_최신_TC_내용을_담는다`.
- [ ] 실패 확인 → 구현: 복사 루프에서 `current = latest.get(caseId)`; `changed = current != null && contentChanged(c, current)`; `copyOf(c, …, keepResults && !changed, qaItemId)`; `current != null` 이면 `copy.refreshSnapshot(current)`.
- [ ] 통과 확인 후 커밋 `feat(testing): 런·업데이트 복제 때 최신 TC 내용으로 채우기`

### Task 3: TC 수정 이력과 진행 중 런 초기화 (백엔드)

**Files:**
- Create: `backend/src/main/resources/db/migration/V36__test_case_history.sql`
- Create: `backend/src/main/java/com/qamanager/testing/TestCaseHistory.java`, `TestCaseHistoryRepository.java`
- Modify: `TestRunCase.java`, `TestRunCaseRepository.java`, `TestingService.java`, `TestingDto.java`, `TestCaseController.java`, `mcp/tools/TestingToolsConfig.java`
- Test: `TestingServiceTest.java`, `mcp/tools/TestingToolsTest.java` 보정

**Interfaces:**
- Produces:
  - 테이블: spec 「데이터」 그대로 (`branchLabel` 제외).
  - `TestCaseHistory(Long caseId, Long memberId, String changesJson, String resetsJson)`; `TestCaseHistoryRepository.findByCaseIdOrderByIdDesc(Long)`.
  - `TestRunCase.hasRecord()` — 정 · 부 결과 중 하나라도 PENDING 이 아니거나 note/subNote 가 있으면 true. `TestRunCase.resetResults()` — result/mainResult/subResult PENDING, note · subNote · executedAt/By · subExecutedAt/By null, qaItemId 유지.
  - `TestRunCaseRepository.findOpenByCaseIdForUpdate(Long caseId)` — `PESSIMISTIC_WRITE`, `c.caseId = :caseId and c.runId in (select r.id from TestRun r where r.closedAt is null)`, 정렬 runId, sortOrder, id.
  - `TestingService.updateCase(Long id, CaseUpdateRequest req, Long memberId)`; `TestingService.listCaseHistory(Long caseId)`.
  - `TestingDto.CaseResponse` 끝에 `Integer resetRuns, Integer resetItems` (평소 null, 수정 응답에서만 채움).
  - `TestingDto.CaseHistoryResponse(Long id, Long memberId, LocalDateTime createdAt, JsonNode changes, JsonNode resets)`;
    changes 원소 `{field, before, after}` (`steps` 는 배열, 나머지 문자열/null), resets 원소 `{runId, runName, platform, mainResult, subResult}`.
  - `GET /api/test-cases/{id}/history` → `List<CaseHistoryResponse>` (TC 없으면 404).
  - MCP `update_test_case`: memberId 전달, 설명에 초기화 안내.

- [ ] 테스트(`TestingServiceTest`):
  - `TC_제목을_고치면_이력이_남고_진행_중_런의_결과가_초기화된다` — 열린 런 100 에 IOS(정 FAIL, note, QA 55 / 부 PASS) · ANDROID(PENDING) 두 항목. 수정 후: 둘 다 제목 최신; IOS 는 result/main/sub PENDING, note null, qaItemId 55; 저장된 이력의 changes 에 `title` before/after, resets 는 IOS 한 건(`mainResult` FAIL, `subResult` PASS, runName); 응답 `resetRuns` 1, `resetItems` 1; memberId 7.
  - `우선순위만_고치면_이력은_남고_결과는_그대로다` — 열린 런 항목 PASS 유지, priority 최신, resets null, 응답 reset 개수 0.
  - `값이_같은_저장은_이력을_남기지_않는다` — 같은 제목 · 같은 스텝 · 이미 null 인 testData 에 `""` → `historyRepository.save` 호출 없음, `findOpenByCaseIdForUpdate` 호출 없음.
  - `종료된_런은_건드리지_않는다` — 레포지토리 쿼리가 열린 런만 돌려주므로, 서비스가 `findByCaseIdIn` 등 다른 경로로 항목을 고치지 않음을 검증(`findOpenByCaseIdForUpdate` 만 사용).
  - `TC_이력은_최신부터_돌려준다` — 404 포함.
- [ ] 실패 확인 → 마이그레이션 · 엔티티 · 구현.
  - 비교는 수정 전 값의 사본(작은 record `CaseSnapshot`)과 수정 후 엔티티로. 텍스트는 `sameText` 규칙.
  - 수행 내용이 바뀌면 항목마다 `hasRecord()` 면 resets 에 추가 → `refreshSnapshot` + `resetResults`. 그 밖의 항목만 바뀌면 `refreshSnapshot` 만.
- [ ] 백엔드 전체 테스트: `cd backend && ./gradlew test` → BUILD SUCCESSFUL
- [ ] 커밋 `feat(testing): TC 수정 이력과 진행 중 런 결과 초기화`

### Task 4: 프론트 — 타입 · 복제 옵션 · TC 변경 이력 · 데모

**Files:**
- Modify: `frontend/app/types/api.ts`, `frontend/app/composables/useTesting.ts`
- Modify: `frontend/app/pages/update/[id]/duplicate.vue`
- Modify: `frontend/app/components/feature/testing/TestCaseDetailPanel.vue` (이력 구역이 커지면 `TestCaseHistoryList.vue` 로 분리)
- Modify: `frontend/app/demo/api.ts`, `frontend/app/demo/seed.ts` (+ 데모 DB 타입)
- Modify: `frontend/i18n/locales/{ko,en}/project.json`, `{ko,en}/testcase*.json`(패널이 쓰는 파일)

**Interfaces:**
- Consumes: Task 1 · 3 의 API.
- Produces: `UpdateDuplicateRequest.excludeConfirmedQa?: boolean`; `TestCase.resetRuns?/resetItems?`; `TestCaseHistoryEntry { id, memberId, createdAt, changes: {field, before, after}[], resets?: {runId, runName, platform, mainResult, subResult}[] }`; `useTesting().caseHistory(caseId)`.

- [ ] 복제 페이지: 「QA 복제」 카드 안에 하위 체크박스 `확인완료 {n}건 제외`. QA 복제가 꺼지면 비활성 + 값 false. 확인완료 건수는 페이지가 이미 불러온 QA 목록/통계에서.
- [ ] TC 상세 패널: 수행 이력 구역 아래 「변경 이력」. 줄: 수정한 사람 · 시각 · 바뀐 항목 이름들 · 「결과 n건 초기화」. 펼치면 이전 → 새 값, 스텝은 단계 목록 두 벌, 초기화 항목은 런 이름(런 링크) · OS · 이전 정/부 결과. 저장 후 `resetItems > 0` 이면 토스트(기존 토스트 수단 사용) 후 이력 다시 불러오기.
- [ ] 데모: `PATCH /api/test-cases/:id` 가 같은 규칙으로 이력 · 초기화; `GET …/history`; 업데이트 복제 `excludeConfirmedQa`; `copyRun` 최신 TC. seed 에 이력 예시 1~2줄.
- [ ] 확인: `cd frontend && npm run typecheck && npm run build` 통과, `grep -rnE '\[-?[0-9.]+px\]|\[#[0-9a-fA-F]{3,8}\]'` 로 손댄 파일에 하드코딩 없음.
- [ ] 커밋 `feat(testing): TC 변경 이력 화면과 복제 옵션`

### Task 5: 문서와 화면 확인

**Files:** `docs/FEATURES.md`, `docs/MCP_INTEGRATION.md`, `docs/API.md`, spec 상태 줄.

- [ ] 문서 갱신 (복제 옵션 · 최신 TC · 변경 이력 · 초기화 규칙 · 마이그레이션 머지 순서).
- [ ] 데모 모드로 프론트를 띄워 화면 확인: 복제 옵션, TC 제목 수정 → 토스트 → 런 항목 대기 · 내용 최신 → 변경 이력 표시. 다크 모드 한 번.
- [ ] 커밋 `docs: TC 수정 이력·런 초기화·복제 옵션`
