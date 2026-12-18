# 테스트 런 시나리오 흐름 분기 구현 계획

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 런 하나에서 공통 시나리오는 한 번만 하고, 갈라지는 시나리오만 케이스별로 수행한다.

**Architecture:** 흐름 계산과 편집은 화면과 분리한 순수 함수 `utils/runFlow.ts` 하나에 둔다. 프론트가 나뉠 항목을 계산해 보내고, 서버는 흐름 JSON 을 보관하며 항목마다 `test_run_suite` 한 줄을 만든다. 그래서 담당자·결과·통계 코드는 지금 구조를 그대로 쓴다.

**Tech Stack:** Spring Boot 4 / Java 25, MariaDB + Flyway, Nuxt 4, Vue Flow 1.48(이미 사용 중), Tailwind

**Spec:** [2026-12-17-test-run-branch-flow-design.md](../specs/2026-12-17-test-run-branch-flow-design.md)

## Global Constraints

- 브랜치는 최신 `origin/main` 에서 `feat/test-run-branch-flow` 로 만든다. `.claude/` 와 `docker-compose.dev.yml` 은 커밋하지 않는다.
- `flow` 를 보내지 않은 런은 만들기·실행·숫자가 지금과 같아야 한다.
- 시나리오 하나는 최대 20개까지 나눈다. `branchKey`·`branchLabel` 은 255자, 카드 id 는 40자, 분기 이름은 50자, 갈래 이름은 30자까지다.
- 새 라이브러리를 넣지 않는다. 프론트 테스트는 Node 내장 `node --test` 로 돌린다(Node 22.18 이상은 `.ts` 를 바로 실행). `~/` 경로는 풀리지 않으므로 `runFlow.ts` 는 `import type` 만 쓴다.
- 디자인 토큰만 쓰고, 손대는 파일의 하드코딩 px·hex 는 토큰으로 바꾼다. 문구는 i18n ko/en `testrun.json` 에 둔다.
- Node 는 `export PATH="$HOME/.nvm/versions/node/v22.22.2/bin:$PATH"`.
- 커밋 메시지 끝에 `Co-Authored-By: Claude Fable 5.2 <noreply@anthropic.com>`. 푸시와 PR 은 따로 요청받았을 때만 한다.

## Review Focus

1. 케이스별로 나눈 뒤 분기를 지우거나 다시 이어 기준이 사라진 경우 → 한 번만 수행으로 돌아가고 오류가 없다. (작업 3)
2. 갈래에만 있던 시나리오의 TC 를 모두 해제한 경우 → 갈래는 남고 다음 카드로 이어지며, 만들기가 막히지 않는다. (작업 4)
3. 이전 런의 시나리오가 삭제된 뒤 그 런에서 시작한 경우 → 남은 카드가 이어지고 나머지 분기는 유지된다. (작업 4)
4. 분기가 여러 번 이어져 경로가 수천 개인 흐름 → 화면이 멈추지 않는다. (작업 3)
5. 같은 TC 가 두 케이스에 있고 한쪽만 Fail → 다른 쪽 줄과 시나리오 제안은 영향을 받지 않는다. (작업 5)

## 파일

| 파일 | 맡는 일 |
|---|---|
| 새 `V34__test_run_flow.sql` | 열 추가 |
| `TestRun`, `TestRunSuite`, `TestingDto`, `TestingService`, `TestAssignmentService`, `TestingToolsConfig` | 저장, 생성, 조회 |
| 새 `frontend/app/utils/runFlow.ts`, `frontend/tests/runFlow.test.ts` | 흐름 계산·편집 |
| 새 `components/feature/testing/RunFlowCanvas.vue` | 편집·읽기 전용이 함께 쓰는 캔버스와 카드 |
| 새 `RunFlowEditor.vue`, `RunFlowNodePanel.vue` | 편집 도구·실행 취소·문제 안내 / 고른 카드의 설정 |
| 새 `RunFlowProgress.vue`, `RunBranchReport.vue` | 실행 화면 흐름 탭 / 케이스별 결과 표 |
| `pages/run/new.vue`, `pages/run/[id].vue`, `testRunSetup.ts`, `testRunMetrics.ts`, `demo/*` | 연결 |

---

### Task 1: 백엔드 저장과 런 생성

**Files:**
- Create: `backend/src/main/resources/db/migration/V34__test_run_flow.sql`
- Modify: `TestRun.java`, `TestRunSuite.java`, `TestingDto.java`, `TestingService.java` (모두 `com/qamanager/testing`)
- Test: `TestingServiceTest.java`

**Interfaces — Produces:**
- `TestRun.getFlowJson()`, `TestRun.drawFlow(String flowJson)`
- `TestRunSuite.placeInFlow(String node, String branchKey, String branchLabel)`, `getFlowNode()`, `getBranchKey()`(기본 `""`), `getBranchLabel()`, `displayName()` → 라벨이 있으면 `이름 · 라벨`
- `TestingDto.RunFlowRequest(JsonNode graph, List<RunFlowScenario> scenarios)`
- `TestingDto.RunFlowScenario(Long suiteId, String node, String branchKey, String branchLabel)`
- `RunCreateRequest` 마지막에 `RunFlowRequest flow`, `RunOwnerRequest` 마지막에 `String branchKey`. 지금의 7개·3개 인자 생성자는 보조 생성자로 남긴다.

- [ ] **1.1** `git fetch origin && git switch -c feat/test-run-branch-flow origin/main`, 스펙과 이 계획을 커밋한다.
- [ ] **1.2** V34 를 쓴다. 열 정의는 스펙 「저장과 서버」 그대로이고, 같은 값으로 엔티티 필드를 만든다.
- [ ] **1.3** 실패하는 테스트를 쓴다. 준비물은 기존 `createRun` 테스트를 따르고, 시나리오 10(TC 1), 20(TC 2), 30(TC 3)에 OS 는 ANDROID·IOS 다.

```java
// 흐름_케이스마다_런_시나리오와_항목을_만든다
// scenarios: (10,"n1","",null) (20,"n2","","일반") (30,"n3","f1:b1","일반") (30,"n3","f1:b2","기업")
assertThat(savedSuites).extracting(TestRunSuite::getSuiteId, TestRunSuite::getSortOrder, TestRunSuite::getBranchKey, TestRunSuite::getBranchLabel)
    .containsExactly(tuple(10L, 0, "", null), tuple(20L, 1, "", "일반"), tuple(30L, 2, "f1:b1", "일반"), tuple(30L, 3, "f1:b2", "기업"));
assertThat(savedCases).filteredOn(c -> c.getCaseId() == 3L).hasSize(4); // 케이스 2 × OS 2
assertThat(savedRun.getFlowJson()).isEqualTo("{\"nodes\":[],\"edges\":[]}");

// 흐름_담당자는_branchKey_가_있으면_그_케이스에만_없으면_모든_케이스에
// owners: (30,"ANDROID",KIM,null) (30,"ANDROID",LEE,"f1:b2")  → 좁은 지정이 순서와 상관없이 우선
assertThat(ownersOf("f1:b1")).containsEntry("ANDROID", KIM);
assertThat(ownersOf("f1:b2")).containsEntry("ANDROID", LEE);

// 흐름_담당자_이어받기는_같은_케이스_먼저_없으면_모두_같을_때만
// 이전 런 30: f1:b1=KIM, f1:b2=LEE. 새 런: f1:b2, f1:b9
assertThat(ownersOf("f1:b2")).containsEntry("ANDROID", LEE);
assertThat(ownersOf("f1:b9")).doesNotContainKey("ANDROID");

// 흐름_검증 — 모두 400: 고른 TC 의 시나리오가 scenarios 에 없음 / 고르지 않은 시나리오가 있음 /
// (30,"f1:b1") 두 번 / 한 시나리오 21개 / owners 의 branchKey 가 흐름에 없음 / suiteOrder 와 함께 보냄
```

- [ ] **1.4** `cd backend && ./gradlew test --tests '*TestingServiceTest'` → 새 테스트만 실패.
- [ ] **1.5** `createRun` 을 구현한다. 시나리오마다 하나이던 `runSuiteIdBySuite` 를 `Map<Long, List<Long>>` 로 바꾸고, `flow` 가 없으면 `orderedSuites` 결과를 `branchKey=""` 한 줄씩으로 본다. 한 경로로 합쳐 기존 동작과 같은 코드를 쓴다. TC 항목은 런 시나리오마다 만든다. `ownersFrom` 은 `Map<Long, List<TestRunSuite>>` 를 돌려준다. 부담당자·확인자도 같은 규칙으로 이어받는다.
- [ ] **1.6** 같은 명령 → 모두 통과. 커밋 `feat(testing): 런 흐름 분기 저장과 케이스별 런 시나리오 생성`.

### Task 2: 백엔드 조회·복제·MCP

**Files:**
- Modify: `TestingDto.java`, `TestingService.java`, `TestAssignmentService.java`, `TestRun.java`, `TestRunSuite.java`, `mcp/tools/TestingToolsConfig.java`, `docs/MCP_INTEGRATION.md`
- Test: `TestingServiceTest.java`, `TestAssignmentServiceTest.java`, `mcp/tools/TestingToolsTest.java`

**Interfaces:**
- Consumes: 작업 1 의 엔티티 메서드
- Produces (응답, 모두 맨 뒤에 추가): `RunDetailResponse.flow: JsonNode`(없으면 null), `RunSuiteResponse.flowNode/branchKey/branchLabel`, `TodoResponse.branchLabel`, `CaseRunItem.branchLabel`

- [ ] **2.1** 실패하는 테스트:

```java
// 런_복제는_흐름과_케이스를_가져간다
assertThat(copiedRun.getFlowJson()).isEqualTo(src.getFlowJson());
assertThat(copiedSuite).extracting(TestRunSuite::getFlowNode, TestRunSuite::getBranchKey, TestRunSuite::getBranchLabel)
    .containsExactly("n3", "f1:b2", "기업");
// 할_일에_케이스_이름이_나온다
assertThat(service.myTodos(ME).getFirst().branchLabel()).isEqualTo("기업");
// 배정_알림은_케이스_이름을_붙인다 (기존 배정 알림 테스트와 같은 준비물, 라벨만 "기업")
assertThat(event.assignedByMember().get(KIM).suiteNames()).containsExactly("앱 로그인 · 기업 (iOS)");
// TC_이력의_항목마다_케이스_이름이_있다
assertThat(service.listCaseRuns(3L).getFirst().items()).extracting(TestingDto.CaseRunItem::branchLabel).containsExactly("일반", "기업");
```

- [ ] **2.2** `copyOf` 두 곳, 응답 매핑, 알림 이름(`displayName()`)을 구현한다. `listCaseRuns` 는 런 시나리오를 id 목록으로 한 번에 읽는다.
- [ ] **2.3** MCP `get_test_run` 설명에 `suites[].branchLabel` 의 뜻을, `create_test_run` 설명에 분기는 화면에서만 만들 수 있음을 적는다. 문서도 같게 고친다.
- [ ] **2.4** `./gradlew test` → 실패 0. 커밋 `feat(testing): 런 조회·복제·할 일·MCP 에 케이스 이름 표시`.

### Task 3: 흐름 계산

**Files:**
- Create: `frontend/app/utils/runFlow.ts`, `frontend/tests/runFlow.test.ts`
- Modify: `frontend/app/types/api.ts`(`RunFlow`, `RunFlowNode`, `RunFlowEdge`, `XY = { x: number; y: number }` — 스펙의 구조), `frontend/package.json`(`"test": "node --test \"tests/**/*.test.ts\""`)

**Interfaces — Produces:**

```ts
export const MAX_VARIANTS = 20
export interface FlowVariant { nodeId: string; suiteId: number; branchKey: string; branchLabel: string | null }
/** 기준으로 고를 수 있는 분기 id, 흐름 순서 */
export function basisOptions(flow: RunFlow, nodeId: string): string[]
/** 카드 하나의 나뉜 항목. skip 포함, 설정 칸의 체크 목록용. naLabel: 「세금계산서」→「세금계산서 해당 없음」 */
export function nodeVariants(flow: RunFlow, nodeId: string, naLabel: (fork: string) => string): FlowVariant[]
/** 런에 넣을 항목, 수행 순서. skip 제외 */
export function flowVariants(flow: RunFlow, naLabel: (fork: string) => string): FlowVariant[]
export type FlowProblemKind = 'unreachable' | 'fewBranches' | 'branchName' | 'forkName' | 'tooMany' | 'allSkipped'
export function flowProblems(flow: RunFlow): { nodeId: string; kind: FlowProblemKind }[]
export interface FlowRow { id: number; flowNode: string | null; branchKey: string }   // 런 시나리오
/** 흐름에서 이어지는 줄. allowed 밖의 줄은 건너뛰고 그 다음을 찾는다 */
export function flowNeighbors(flow: RunFlow, rows: FlowRow[], rowId: number, allowed: Set<number>): { prev: number[]; next: number[] }
/** 리포트: 분기 → 갈래 → 런 시나리오 id. outside 는 어느 갈래에도 들지 않는 줄 */
export function branchRows(flow: RunFlow, rows: FlowRow[]): { forkId: string; name: string; branches: { id: string; label: string; rowIds: number[] }[]; outside: number[] }[]
```

규칙 중 시그니처로 드러나지 않는 것:
- 조합은 위상 순서로 카드마다 `Set<조합>` 을 넘겨 구한다. 기준 분기만 조합에 남기므로 경로 수와 상관없다. 조합이 20개를 넘으면 그 카드에서 멈추고 `tooMany` 로 본다.
- 갈래에서 나가는 화살표가 있을 때만 그 갈래가 다음 카드에 닿는다.
- `basis` 에 남은 분기가 더 이상 고를 수 없으면 무시한다. 저장된 값은 지우지 않는다(실행 취소로 돌아올 수 있다).
- `branchLabel` 은 그 카드로 오는 모든 경로에서 같은 갈래인 분기와 기준 분기를 흐름 순서로 ` · ` 로 잇는다. 없으면 null.
- 리포트 줄: 시작 → 그 카드의 조합(항목의 `branchKey` 와 맞는 것)에 그 갈래가 있거나, 그 카드에서 그 분기까지 갈 수 있으면 넣는다.

- [ ] **3.1** 실패하는 테스트. 공통 준비물 `TAX` 는 `시작 → 로그인(1) → 회원 유형(f1) { 일반 b1 → 주문 확인(3), 기업 b2 → 세금계산서(f2) { 발행 b3 → 3, 미발행 b4 → 3 } }, 주문 확인 → 로그아웃(4)` 다.

```ts
test('기준 분기에 따라 나뉜다', () => {
  assert.deepEqual(basisOptions(TAX, 'n3'), ['f1', 'f2'])
  assert.deepEqual(keys(TAX, []), [''])
  assert.deepEqual(labels(TAX, ['f1']), ['일반', '기업'])
  assert.deepEqual(keys(TAX, ['f1', 'f2']), ['f1:b1|f2:', 'f1:b2|f2:b3', 'f1:b2|f2:b4'])
  assert.deepEqual(labels(TAX, ['f1', 'f2']), ['일반 · 세금계산서 해당 없음', '기업 · 발행', '기업 · 미발행'])
})
test('한 갈래를 끝까지 놓은 뒤 다음 갈래, 마지막에 합류', () => {
  // 1 → f1 { b1 → 2 → 5, b2 → 3 }, 5 → 4, 3 → 4
  assert.deepEqual(flowVariants(LANES, na).map((v) => v.suiteId), [1, 2, 5, 3, 4])
})
test('한 갈래에만 있는 시나리오는 나뉘지 않고 라벨만 있다', …)        // branchKey '', branchLabel '기업'
test('skip 한 케이스는 빠지고 모두 빼면 allSkipped', …)
test('이어진 분기는 실제로 있는 조합만', …)                          // 2 × 2 → 4, 기준 하나 → 2
test('기준으로 고른 분기가 사라지면 한 번만', …)                       // Review Focus 1
test('다음이 없는 갈래는 문제가 아니다', () => assert.deepEqual(flowProblems(OPEN_END), []))
test('문제: 닿지 않는 카드, 갈래 하나, 빈·겹친 이름, 21개', …)
test('분기 14개가 이어져도 1초 안에 계산한다', …)                      // Review Focus 4, 기준 없음 → 1개
test('이전·다음은 같은 갈래끼리', () => {
  // 주문 확인과 로그아웃을 모두 f1 기준으로 나눔
  assert.deepEqual(flowNeighbors(flow, rows, orderB1, all).next, [logoutB1])
  assert.deepEqual(flowNeighbors(flow, rows, login, all).next, [orderB1, orderB2])
})
test('맡지 않은 시나리오는 건너뛴다', …)                             // allowed 에서 주문 확인을 빼면 로그인 → 로그아웃 둘
test('리포트 줄은 항목의 케이스로 정한다', () => {
  // 주문 확인을 f2 기준으로만 나눔
  assert.deepEqual(rowsOf('f1', 'b1'), [login, orderNone, logout])
  assert.deepEqual(rowsOf('f1', 'b2'), [login, orderIssued, orderNot, logout])
  assert.deepEqual(rowsOf('f2', 'b3'), [login, orderIssued, logout])
  assert.deepEqual(outsideOf('f2'), [orderNone])
})
```

- [ ] **3.2** `npm test` → 실패 확인 → 구현 → 통과. `npm run typecheck` 통과.
- [ ] **3.3** 커밋 `feat(testing): 런 흐름 분기 계산`.

### Task 4: 흐름 편집과 이어받기

**Files:** Modify `runFlow.ts`, `runFlow.test.ts`

**Interfaces — Produces** (모두 새 `RunFlow` 를 돌려주고 받은 값은 바꾸지 않는다):

```ts
export type FlowPort = { nodeId: string; branchId?: string }
export interface ForkNames { fork: (n: number) => string; branch: (n: number) => string }   // 「분기 1」「케이스 1」
export function chainFlow(suiteIds: number[]): RunFlow
export function hasFork(flow: RunFlow): boolean
/** 다음이 이미 있는 시나리오·시작에서 하나 더 이으면 분기를 끼운다. 갈래의 다음은 바꾼다. 되돌아가면 null */
export function connect(flow: RunFlow, from: FlowPort, to: string, names: ForkNames): RunFlow | null
/** 「다음」 목록. null 은 여기서 끝. 되돌아가면 null 반환 */
export function setNext(flow: RunFlow, from: FlowPort, to: string | null): RunFlow | null
export function addForkAfter(flow: RunFlow, nodeId: string, names: ForkNames): RunFlow
export function updateFork(flow: RunFlow, forkId: string, patch: { name?: string; branches?: { id: string; label: string }[] }): RunFlow
export function removeFork(flow: RunFlow, forkId: string): RunFlow
export function removeScenario(flow: RunFlow, suiteId: number): RunFlow
/** before: 빼기 직전의 흐름. 앞뒤 연결이 그대로면 제자리, 아니면 이어지지 않은 카드 */
export function restoreScenario(flow: RunFlow, suiteId: number, before: RunFlow | null): RunFlow
export function autoLayout(flow: RunFlow): RunFlow
/** 이전 런의 흐름. keep: 이번에 다시 할 런 시나리오 id, suites: 지금 있는 시나리오 */
export function restoreFlow(flow: RunFlow, rows: (FlowRow & { suiteId: number | null })[], keep: Set<number>, suites: Set<number>): RunFlow
```

- 새 id 는 흐름 안에서 쓰지 않은 가장 작은 번호로 `n1`, `f1`, `b1`, `e1`.
- `updateFork` 로 갈래를 지우면 그 갈래의 화살표도 지운다.
- `removeFork` 는 들어오던 화살표를 첫 갈래의 다음에 잇고, 기준과 `skip` 에서 그 분기를 뺀다.

- [ ] **4.1** 실패하는 테스트:

```ts
test('다음이 있는 시나리오에서 하나 더 이으면 분기가 생긴다', …)   // 이름 「분기 1」, 갈래 「케이스 1」→원래 다음, 「케이스 2」→새 카드
test('시작에서도 분기가 생긴다', …)
test('되돌아가는 연결은 null', …)                              // connect, setNext 모두
test('갈래의 유일한 시나리오를 빼면 갈래가 합류 카드로 이어진다', …)  // Review Focus 2: flowProblems 는 []
test('마지막 시나리오를 빼면 앞 카드에서 끝난다', …)
test('되살리면 제자리로, 연결이 바뀌었으면 이어지지 않은 카드로', …)  // 뒤의 경우 flowProblems 는 unreachable
test('분기를 지우면 첫 갈래만 이어지고 기준에서 빠진다', …)
test('이전 런: 기업만 실패했으면 일반은 skip', …)
test('이전 런: 지워진 시나리오와 다시 할 것이 없는 시나리오는 빠지고 분기는 남는다', …)  // Review Focus 3
test('이전 런에서 이미 뺐던 케이스는 전체 범위에서도 skip', …)
test('자동 정렬은 모든 화살표가 왼쪽에서 오른쪽이고 카드가 겹치지 않는다', …)
```

- [ ] **4.2** 구현 → `npm test` 통과. 커밋 `feat(testing): 런 흐름 편집과 이전 런 이어받기`.

### Task 5: 공통 타입·데모 API·이름 표시

**Files:**
- Modify: `types/api.ts`, `utils/testRunMetrics.ts`, `demo/{api,db,seed}.ts`, `pages/run/[id].vue`, `TestRunSuitePanel.vue`, `TestRunAssignees.vue`, `TestRunReport.vue`, `MyTestTodos.vue`, `TestCaseDetailPanel.vue`, `pages/qa/new.vue`, i18n
- Test: `frontend/tests/caseRows.test.ts`, 새 `frontend/app/utils/caseRows.ts`

**Interfaces — Produces:**
- `caseRowKey(c: { caseId: number | null; runSuiteId?: number | null }): string | null` in `utils/caseRows.ts` — `caseId` 가 없으면 null. `groupCaseRows` 가 쓴다.
- `suiteTitle(s: { name: string; branchLabel?: string | null }): string` in `utils/caseRows.ts`
- 타입: `TestRunDetail.flow?: RunFlow | null`, `TestRunSuite.flowNode?/branchKey?/branchLabel?`, `TestTodo.branchLabel?`, `TestCaseRunItem.branchLabel?`, `TestRunCreateRequest.flow?: { graph: RunFlow; scenarios: { suiteId: number; node: string; branchKey: string; branchLabel: string | null }[] }`, `owners[].branchKey?`

- [ ] **5.1** 실패하는 테스트: 같은 `caseId` 라도 `runSuiteId` 가 다르면 키가 다르다(Review Focus 5), 같으면 OS 가 달라도 같다, `caseId` 가 없으면 null.
- [ ] **5.2** 구현하고, 시나리오 이름이 보이는 곳(왼쪽 목록, 시나리오 패널 제목과 이전·다음, 담당자 탭, 리포트 시나리오 표, 할 일, TC 이력 항목, 이 화면들의 `aria-label`)을 `suiteTitle` 로 바꾼다. QA 초안의 본문에 `케이스: 기업` 줄을 넣는다.
- [ ] **5.3** 데모 API 의 런 생성·상세·복제·할 일이 작업 1·2 와 같은 규칙으로 동작하게 하고, 시드에 회원 유형 분기가 있는 진행 중 런을 하나 넣는다(기업의 주문 확인만 Fail).
- [ ] **5.4** `npm test && npm run typecheck` 통과. 데모에서 시드 런을 열어 `주문 확인 · 일반`, `주문 확인 · 기업` 이 따로 보이고 기존 런의 숫자가 그대로인지 확인. 커밋 `feat(testing): 화면과 데모에 케이스별 시나리오 표시`.

### Task 6: 새 런 화면의 캔버스

**Files:**
- Create: `RunFlowCanvas.vue`, `RunFlowEditor.vue`, `RunFlowNodePanel.vue`
- Modify: `pages/run/new.vue`, `utils/testRunSetup.ts`, `tailwind.config.ts`(캔버스 높이 `h-canvas` 560px), `CLAUDE.md`(토큰 표), i18n

**Interfaces:**
- Consumes: 작업 3·4 함수 전부
- Produces:
  - `RunFlowCanvas` props `{ flow, cards: Map<number, FlowCard>, selectedId: string | null, readonly: boolean, problems: string[] }`, emits `select(id: string | null)`, `connect(from: FlowPort, to: string)`, `disconnect(edgeId: string)`, `move(id: string, position: XY)`, `open(rowId: number)`
  - `FlowCard { name: string; count: string; lines: { label: string; text: string; rowId?: number; result?: TestRunCaseResult }[] }`
  - `RunFlowEditor` `v-model:flow`, `v-model:branch-owners`, emit `remove(suiteId)`
  - `testRunSetup.ts`: `BranchOwnerPlan = Map<string, Partial<Record<PlatformKey, number>>>`(키 `suiteId/branchKey`), `branchOwner(owners, branchOwners, suiteId, branchKey, key): number`(케이스 지정이 없으면 시나리오 담당자)

- [ ] **6.1** `new.vue` 에 `flow = ref<RunFlow | null>(null)` 을 둔다. null 이면 지금의 `ScenarioFlow`, 값이 있으면 `RunFlowEditor`. 「분기 추가」는 지금 순서의 `chainFlow` 를 첫 카드를 고른 상태로 연다. 분기는 아직 넣지 않고, 설정 칸의 「뒤에 분기 추가」로 넣을 자리를 정하게 한다. 「한 줄로 보기」는 `hasFork` 가 거짓일 때만 보이고 순서를 `order` 로 되돌린다.
- [ ] **6.2** TC 선택과 흐름을 맞춘다: 시나리오의 첫 TC 를 고르면 `restoreScenario`, 마지막 TC 를 해제하면 `removeScenario`. 캔버스의 × 는 지금의 `removeScenario(suiteId)` 를 부른다.
- [ ] **6.3** 캔버스: 카드 점 끌기, 화살표 선택 후 Delete, 카드 위치 옮기기, 다음 없는 갈래의 「여기서 끝」. 배경 점 색은 `theme('colors.slate.*')` 를 CSS 변수로 넘긴다.
- [ ] **6.4** 설정 칸: 시나리오(한 번만/케이스별, 기준, 케이스 체크, OS별 담당자, 다음, 뒤에 분기 추가, 빼기) / 분기(이름, 갈래 이름·순서·추가·삭제·다음, 분기 지우기). 기준이 없는 시나리오에는 「케이스별」을 끄고 이유를 적는다.
- [ ] **6.5** 실행 취소·다시 실행(버튼, ⌘Z/⇧⌘Z, 입력 칸 안에서는 동작하지 않음, 최대 50), 자동 정렬. `connect`/`setNext` 가 null 이면 「앞 시나리오로 되돌아가는 연결은 만들 수 없습니다」를 보인다.
- [ ] **6.6** `flowProblems` 를 문장 버튼으로 보이고, 있으면 만들기를 끈다.
- [ ] **6.7** 시나리오 줄에서 담당자를 바꾸면 그 OS 의 케이스별 지정을 지우고 모두에 적용한다. 케이스마다 다르면 「여러 명」.
- [ ] **6.8** 제출: `flow` 가 있고 `hasFork` 면 `flow` 와 케이스별 `owners` 를 보내고 `suiteOrder` 는 뺀다. 분기가 없으면 지금과 같은 요청이고, 캔버스를 열어 둔 상태면 `suiteOrder` 는 `flowVariants` 의 순서다. 항목 수는 케이스까지 센다. 이탈 확인(`dirty`)에 흐름 변경을 넣는다.
- [ ] **6.9** 데모 확인: 로그인 → 회원 유형(일반/기업) → 주문 확인(케이스별) → 로그아웃을 만들고 항목 수가 미리보기와 같은지, 키보드만으로 같은 흐름이 되는지, 390px 에서 설정 칸이 아래에 놓이고 가로로 넘치지 않는지, 다크모드, 분기 없이 만든 요청 본문에 `flow` 가 없는지. 커밋 `feat(testing): 새 런에서 시나리오 흐름 분기 만들기`.

### Task 7: 이전 런에서 시작

**Files:** Modify `pages/run/new.vue`, `utils/testRunSetup.ts`

- [ ] **7.1** `runSuiteIdsInScope(runCases: TestRunCase[], scope: SourceScope): Set<number>` 를 `testRunSetup.ts` 에 추가한다(기존 `IN_SCOPE` 사용). `applySource` 는 원본에 `flow` 가 있으면 `restoreFlow` 결과를 쓰고 `branchOwners` 를 런 시나리오 담당자로 채운다. 케이스마다 담당자가 같으면 시나리오 담당자에만 넣는다. 없으면 `flow = null`.
- [ ] **7.2** `fromRun` 의 `deletedCases` 는 삭제된 TC 가 케이스마다 있어도 한 번만 센다. 런 시나리오 id 대신 원본 시나리오로 묶는다.
- [ ] **7.3** 데모 확인: 시드 런에서 「실패·차단만」 → 주문 확인은 기업만 체크, 로그인은 빠짐, 바로 만들 수 있음. 「전체」 → 원래 흐름과 같음. 커밋 `feat(testing): 이 구성으로 새 런에서 흐름 이어받기`.

### Task 8: 실행 화면과 리포트

**Files:**
- Create: `RunFlowProgress.vue`, `RunBranchReport.vue`
- Modify: `pages/run/[id].vue`, `TestRunSuitePanel.vue`, `TestRunReport.vue`, i18n

**Interfaces:**
- Consumes: `flowNeighbors`, `branchRows`, `RunFlowCanvas`(readonly), `combinedByCase`, `resultStats`, `combineResults`
- Produces: `TestRunSuitePanel` 의 `prev`/`next` 를 `TestRunSuite[]` 로 바꾼다.

- [ ] **8.1** `flow` 가 있을 때만 `?view=flow` 탭을 보인다. 없는 런에서 그 주소로 오면 케이스 보기로 연다. 카드에는 케이스마다 진행 수(수행/전체)와 종합 결과, 줄을 누르면 `openSuitePanel`.
- [ ] **8.2** `suiteNeighbors`: `flow` 가 있으면 `flowNeighbors`(범위가 내 담당이면 `allowed` 는 내 시나리오), 없으면 지금 규칙을 배열로 감싼다. 버튼이 여럿이면 세로로 쌓는다.
- [ ] **8.3** `RunBranchReport`: 분기마다 표 하나. 열은 TC, Pass, Fail, Block, 미수행, 결과. TC 단위(`combinedByCase`)로 세고 결과는 `combineResults`. Skip·NT·NA 가 있으면 「기타」 열을 더해 합이 맞게 한다. 표 아래에 「공통 시나리오는 케이스마다 포함되어 합계가 런 전체보다 큽니다」와 빠진 항목 수를 적는다.
- [ ] **8.4** 데모 확인: 시드 런에서 일반 줄 Fail 0, 기업 줄 Fail 1 이상, 런 합계의 TC 수에 로그인이 한 번만 셈. 주문 확인 · 기업의 다음이 로그아웃인지. 분기 없는 런에 흐름 탭과 표가 없는지. 커밋 `feat(testing): 실행 화면 흐름 탭과 케이스별 결과 표`.

### Task 9: 전체 확인과 문서

- [ ] **9.1** `docs/FEATURES.md` 의 테스트 런 절에 분기 만들기, 케이스별 수행, 흐름 탭, 케이스별 결과, 이어받기를 적는다.
- [ ] **9.2** 임시 MariaDB 에 V33 까지 적용해 런을 넣고 V34 적용 전후의 런 통계가 같은지 비교한다. 운영 DB 와 연결된 `newintopet` 은 쓰지 않는다.
- [ ] **9.3** 임시 DB 를 쓰는 실제 서버와 프론트를 띄워 만들기 → 정·부 결과 기록 → 리포트 → 이 구성으로 새 런 → 런 복제 → 업데이트 복제를 확인한다. 띄운 서버와 DB 는 끝나면 정리한다.
- [ ] **9.4** `./gradlew test`, `npm test`, `npm run typecheck`, `npm run build`, `git diff --check`, 하드코딩 검색(CLAUDE.md 의 grep)을 바꾼 파일에 돌린다.
- [ ] **9.5** 커밋 `docs: 테스트 런 흐름 분기`.
