# 테스트 케이스 수정 이력 · 진행 중 런 초기화 · 복제 옵션 설계

날짜: 2026-12-18 · 상태: 승인 · 구현됨
앞선 작업: [정·부 담당자별 결과](2026-12-16-test-run-owner-results-design.md) · [런 흐름 분기](2026-12-17-test-run-branch-flow-design.md)(PR #22, 미머지)

## 배경과 목적

- 업데이트를 복제하면 QA 를 전부 가져오거나 하나도 안 가져온다. 이미 확인완료된 QA 까지 새 버전에 따라온다.
- 런은 만들 때의 TC 내용을 복사해 둔다. 복제한 런도 그 옛 내용을 그대로 복사하므로, 그 사이 TC 를 고쳤어도 새 런에는 반영되지 않는다.
- TC 를 고쳐도 누가 무엇을 바꿨는지 남지 않는다.
- 진행 중인 런에서 이미 Pass 로 적은 항목은 TC 가 바뀌어도 Pass 로 남는다. 바뀐 내용으로 다시 점검했는지 알 수 없다.

목적: 새 버전으로 넘어갈 때 끝난 QA 는 두고 가고, 런은 항상 지금의 TC 내용을 기준으로 하며, TC 가 바뀌면 그 사실과 그 때문에 다시 점검해야 하는 항목이 기록으로 남는다.

## 목표 / 하지 않는 것

- 목표
  1. 업데이트 복제에 「확인완료 QA 제외」 옵션 (화면 · API · MCP `duplicate_update`).
  2. 런 복제와 업데이트 복제로 만든 런은 TC 의 최신 내용을 담는다.
  3. TC 수정 이력을 저장하고 TC 상세에 보인다.
  4. TC 의 수행 내용이 바뀌면 진행 중인 런의 해당 항목을 최신 내용으로 바꾸고 결과를 초기화하며, 초기화한 내역을 3의 이력에 함께 남긴다.
- 하지 않는 것
  - 이력에서 이전 내용으로 되돌리기.
  - TC 생성 · 삭제 · 순서 변경 · 시나리오 이동의 이력.
  - 종료된 런의 내용이나 결과를 바꾸는 것.
  - 런 항목에 「TC 수정됨」 배지 (`origin/feat/test-run-duplicate-latest-tc` 가 `case_updated_at` 컬럼으로 추가함 — 이 작업은 그 컬럼을 만들지 않는다).
  - 초기화 알림(Teams · 앱 알림).
- 피해야 할 결과
  - 우선순위나 분류만 고쳤는데 결과가 날아가는 것.
  - 종료된 런의 숫자가 바뀌는 것.
  - 초기화로 QA 연결이 끊겨 어떤 버그 때문에 Fail 이었는지 잃는 것.
  - 옵션을 안 보내는 기존 API · MCP 호출의 동작이 달라지는 것(2번의 최신 내용 반영은 예외 — 의도한 변경).

## 방식

검토한 방식:

- **A. TC 를 저장할 때 바로 처리 (선택)** — `updateCase` 가 한 트랜잭션에서 이력을 쓰고 진행 중 런 항목을 갱신 · 초기화한다. 화면 · MCP 어느 경로로 고쳐도 같은 결과이고, 이력과 초기화가 어긋날 수 없다.
- B. 런을 열 때 비교해서 초기화 — 런을 아무도 열지 않으면 초기화되지 않고, "누가 고쳐서 초기화됐는지"를 남기기 어렵다.
- C. 수정 이벤트를 발행하고 따로 처리 — 실패하면 이력과 런이 어긋난다. 이 규모에는 과하다.

선행 브랜치(`origin/feat/test-run-duplicate-latest-tc`) 위에 쌓지 않고 `main` 에서 따로 만든다(사용자 결정). 그 브랜치와 `TestRunCopier` · `TestRunCase` 가 겹치므로 나중에 머지하는 쪽이 충돌을 푼다.

## 규칙

### 「수행 내용」 과 「그 밖의 항목」

- **수행 내용:** 제목 · 사전 조건 · 테스트 데이터 · 스텝. 지금 「런 이후 내용 바뀜」 표시가 쓰는 기준(`TestingService.contentChanged`)과 같다. 빈 값과 null 은 같게 본다.
- **그 밖의 항목:** 우선순위 · 코드 · 중분류 · 소분류 · 화면 ID · 요구사항 ID.
- 시나리오 이동은 이력 대상이 아니다.

### 1. 확인완료 QA 제외

- 요청에 선택값 `excludeConfirmedQa`(Boolean, 없으면 false) 추가. `copyQaItems` 가 false 면 무시한다.
- 켜면 상태가 확인완료(`QaStatus.CONFIRMED`)인 QA 는 복제하지 않는다.
- 결과를 유지해 복제한 런 항목이 제외된 QA 에 연결돼 있었다면, 지금 규칙(복제 안 한 QA 는 원본 링크 유지)대로 원본 QA 를 가리킨다.
- 화면: 복제 페이지의 「QA 항목 n건도 복제」 아래에 체크박스. QA 복제를 켰을 때만 고를 수 있고, 확인완료 QA 가 몇 건인지 문구에 보인다.
- MCP `duplicate_update` 에 `excludeConfirmedQa?` 추가.

### 2. 복제 시 최신 TC

- 런 단독 복제(`duplicateRun`)와 업데이트 복제 모두 적용. 옵션 없이 항상.
- 복제하는 항목마다 원본 TC 를 찾아, 있으면 스냅샷 전체(수행 내용 + 그 밖의 항목)를 최신으로 채운다.
- TC 가 삭제됐으면 옛 스냅샷을 그대로 복사한다.
- 결과를 유지하는 복제에서 **수행 내용이 원본 런 항목과 달라진** 항목은 결과 · 메모 · QA 링크 없이 대기로 시작한다(이전 결과는 옛 내용 기준이므로). 그 밖의 항목만 달라졌으면 결과를 유지한다.
- 시나리오(런 스위트)의 이름 · 상태 등은 지금처럼 복사한다.

### 3. TC 수정 이력

- `updateCase` 로 수행 내용이나 그 밖의 항목이 실제로 바뀌었을 때만 한 줄 남긴다. 값이 같은 저장은 남기지 않는다.
- 한 줄 = 수정한 사람 · 시각 · 바뀐 항목 목록(항목별 이전 값 → 새 값) · 초기화한 런 항목 목록(4번).
- 수정한 사람: 화면은 로그인한 멤버, MCP 는 토큰의 멤버.
- TC 를 지우면 이력도 함께 지운다(FK CASCADE).
- 조회 API: `GET /api/test-cases/{id}/history` — 최신부터.
- 화면: TC 상세 패널에 「변경 이력」 탭(내용 · 수행 이력 옆). 줄마다 수정한 사람 · 시각 · 바뀐 항목 이름을 보이고, 펼치면 이전 → 새 값(스텝은 단계별로)과 초기화된 런 항목을 보인다.

### 4. 진행 중 런 초기화

- 대상 런: `closed_at` 이 null 인 런 전부(업데이트 상태와 무관).
- 대상 항목: 그 런들에서 `case_id` 가 수정한 TC 인 실행 항목 전부. OS 별 · 케이스별 분기로 여러 번 들어가 있으면 전부.
- **수행 내용이 바뀐 수정:**
  - 항목의 스냅샷 전체를 최신으로 바꾼다.
  - 정 · 부 결과를 대기로, 정 · 부 메모 · 수행 시각 · 기록한 사람을 비운다. 종합 결과도 대기가 된다.
  - 연결된 QA 링크는 유지한다.
  - 이력에는 결과나 메모가 있던 항목만 적는다: 런 id · 런 이름 · OS · 분기 이름 · 이전 정 결과 · 이전 부 결과. (이미 대기였던 항목은 내용만 바뀌고 이력에는 안 적는다.)
- **그 밖의 항목만 바뀐 수정:** 진행 중 런 항목의 해당 값만 최신으로 맞추고 결과는 건드리지 않는다.
- 시나리오(런 스위트)의 상태 · 결과 · 날짜는 건드리지 않는다. 사람이 직접 고르는 값이다.
- 종료된 런은 아무것도 바꾸지 않는다. TC 상세의 「런 이후 내용 바뀜」 표시가 계속 알려 준다.
- 동시 저장: 결과 저장(`updateRunCase`)이 쓰는 행 잠금과 같은 잠금으로 항목을 읽어, 초기화와 결과 저장이 겹쳐도 한쪽이 사라지지 않게 한다.
- 화면: TC 를 저장한 뒤 초기화된 항목이 있으면 패널 안에 「진행 중인 테스트 런 n개의 결과 m건을 초기화했습니다」 안내 줄(앱에 토스트가 없어 안내 줄로 구현).

## 데이터

`V36__test_case_history.sql` — V34 는 PR #22, V35 는 `feat/test-run-duplicate-latest-tc` 가 쓴다.

```
test_case_history
  id            BIGINT PK
  case_id       BIGINT NOT NULL  FK test_case ON DELETE CASCADE
  member_id     BIGINT NULL      (수정한 사람, 멤버 삭제 대비 FK 없음)
  changes_json  LONGTEXT NOT NULL  [{ field, before, after }]
  resets_json   LONGTEXT NULL      [{ runId, runName, platform, branchLabel, mainResult, subResult }]
  created_at    DATETIME NOT NULL
  INDEX (case_id, id)
```

- `field`: `title` `precondition` `testData` `steps` `priority` `code` `categoryMid` `categorySub` `screenId` `requirementId`. `steps` 의 before/after 는 스텝 배열, 나머지는 문자열.
- 런 이름 · 분기 이름은 그때의 값을 복사해 둔다(런이 지워져도 이력이 읽힌다). `branchLabel` 은 PR #22 가 머지된 뒤에만 채운다.

**머지 순서:** Flyway 는 순서 어긋난 마이그레이션을 허용하지 않는다. 이 브랜치는 V34 · V35 가 `main` 에 들어간 뒤에 머지하거나, 먼저 머지해야 하면 번호를 그때 비어 있는 다음 번호로 바꾼다.

## API 변경 요약

| 대상 | 변경 |
|---|---|
| `POST /api/updates/{id}/duplicate` | `excludeConfirmedQa?: boolean` |
| `PATCH /api/test-cases/{id}` | 응답에 `resetRuns` · `resetItems` 개수 (없으면 0) |
| `GET /api/test-cases/{id}/history` | 새로 추가 |
| MCP `duplicate_update` | `excludeConfirmedQa?` |
| MCP `update_test_case` | 설명에 "진행 중 런 결과가 초기화될 수 있음" 을 적고, 응답에 초기화 개수 |

## 화면 · 데모 · 문서

- `frontend/app/pages/update/[id]/duplicate.vue` — 옵션 체크박스.
- `TestCaseDetailPanel.vue` — 「변경 이력」 구역, 저장 후 토스트.
- 데모(`frontend/app/demo/api.ts` · `seed.ts`) — 같은 규칙으로 동작하게 하고 이력 예시 한두 줄.
- i18n ko/en. 디자인 토큰만 사용.
- `docs/FEATURES.md` · `docs/MCP_INTEGRATION.md` · `docs/API.md` 갱신.

## 테스트

- 백엔드 단위 테스트: 확인완료 제외, 복제 시 최신 내용 · 삭제된 TC · 결과 유지 + 내용 변경, 이력 생성 조건, 진행 중/종료 런 구분, 정 · 부 초기화와 QA 링크 유지, 그 밖의 항목만 바뀐 경우.
- 프론트: 타입 검사 · 빌드 · 기존 테스트, 데모 로직 테스트가 있으면 추가.
- 화면에서 복제 옵션, TC 수정 → 런 초기화 → 이력 표시 확인.

## 구현자가 정할 것

- 이력 구역의 세부 모양(펼침 방식, 스텝 비교 표시).
- 서비스 분리 여부(`TestingService` 안에 둘지 `TestCaseHistoryService` 로 뺄지).
