# MCP 연동 (AI 도구 연결)

Claude 같은 AI 도구가 내 계정으로 QA Manager 의 QA 를 조회하고, 등록하고, 댓글을 달 수 있게 하는 기능입니다. QA Manager 가 **MCP(Model Context Protocol) 서버**이자 **OAuth 2.1 인가 서버** 역할을 합니다. 도구는 기존 서비스 코드를 그대로 호출하므로 알림 · 변경 이력 · 검색 색인 · GitHub 연동이 웹에서 작업할 때와 똑같이 일어납니다.

> **기본값은 꺼짐입니다.** `MCP_ENABLED=false` 인 동안 `/api/mcp`, `/api/oauth/**`, `/.well-known/oauth-*` 는 전부 404 를 돌려줍니다. 예외는 로그인 쿠키로 쓰는 설정 화면용 `/api/mcp/info`, `/api/mcp/connections` 뿐이라, 꺼져 있어도 기존 연결을 보고 해제할 수 있습니다(꺼도 연결이 폐기되지는 않고, 다시 켜면 수명이 남은 연결은 되살아납니다). 공개 노출 기능이라 운영자가 명시적으로 켜야 합니다.

## 1. 무엇을 할 수 있나

서버 이름은 `qa-manager`, 도구는 41개입니다(QA·댓글 17개, 업데이트 5개, 테스트 19개). 테스트 플로우는 화면에서 비활성이라 도구도 등록하지 않습니다. 범위(scope) `qa:read` 는 조회 도구, `qa:write` 는 등록·수정 도구에 필요합니다. 연결 시 범위를 지정하지 않으면 둘 다 부여됩니다.

| 도구 | 범위 | 하는 일 | 주요 인자 |
|---|---|---|---|
| `list_projects` | `qa:read` | 프로젝트 목록 | `status?` |
| `list_updates` | `qa:read` | 프로젝트의 업데이트(버전) 목록 — QA 등록에 `updateId` 가 필요 | `projectId` |
| `list_members` | `qa:read` | 활성 멤버 id·이름·username (담당자 지정·멘션용) | `query?` |
| `search_qa` | `qa:read` | 조건으로 QA 목록 (페이지당 20개, `page` 는 0부터). `testCaseId` 면 그 테스트 케이스에서 나온 QA 전부 | `projectId?` `updateId?` `status?` `priority?` `testCaseId?` `mine?` `page?` |
| `find_qa_by_text` | `qa:read` | 제목·본문·댓글 텍스트로 QA 찾기 (통합 검색 사용) | `keyword` `page?` |
| `get_qa` | `qa:read` | QA 상세 + 웹 링크 | `qaId` |
| `list_comments` | `qa:read` | QA 의 댓글·답글 | `qaId` |
| `create_qa` | `qa:write` | QA 등록 (테스터는 연결한 본인). 런에서 FAIL 로 만들면 `testCaseId` 에 그 항목의 `caseId` | `updateId` `title` `description?` `category?` `priority?` `status?` `assignee1Id?` `assignee2Id?` `testCaseId?` `createGithubIssue?` |
| `add_comment` | `qa:write` | 댓글·답글 등록 + 멘션 | `qaId` `content` `parentId?` `mentionMemberIds?` |
| `update_qa` | `qa:write` | QA 수정 — 상태·우선순위·담당자·테스터(0 이면 해제)·제목·설명·분류·업데이트 이동 (보낸 항목만) | `qaId` `status?` `priority?` `assignee1Id?` `assignee2Id?` `testerId?` `title?` `description?` `category?` `updateId?` |
| `delete_qa` | `qa:write` | QA 삭제 (댓글·이력 함께) | `qaId` |
| `list_qa_history` | `qa:read` | QA 변경 이력, 최신부터 (`canRevert` 표시) | `qaId` |
| `revert_qa_history` | `qa:write` | 본인 변경 이력 한 건 되돌리기 | `qaId` `historyId` |
| `get_qa_dashboard_stats` | `qa:read` | QA 현황 집계 (대시보드와 같은 숫자) | `mine?` |
| `update_comment` | `qa:write` | 본인 댓글 본문 수정 (이미지 유지) | `commentId` `content` |
| `delete_comment` | `qa:write` | 본인 댓글 삭제 | `commentId` |
| `toggle_comment_reaction` | `qa:write` | 댓글 이모지 반응 달기 / 떼기 | `commentId` `emoji` |
| `create_update` | `qa:write` | 프로젝트에 업데이트(버전) 생성 — `description` 은 화면의 '내용'(Markdown) | `projectId` `version` `title` `description?` `status?` |
| `update_update` | `qa:write` | 업데이트 수정 — 버전·제목·내용(`description`, Markdown)·상태 (보낸 항목만) | `updateId` `version?` `title?` `description?` `status?` |
| `duplicate_update` | `qa:write` | 업데이트를 새 버전으로 복제 (런은 항상. `moveQaItems` 면 확인완료가 아닌 QA 를 새 업데이트로 이관, `copyTestResults` 면 결과도) | `updateId` `version` `title` `moveQaItems?` `copyTestResults?` |
| `reorder_updates` | `qa:write` | 업데이트 노출 순서 변경 (프로젝트의 업데이트 id 전부) | `projectId` `updateIds[]` |
| `delete_update` | `qa:write` | 업데이트 삭제 (QA·런 함께). 미해결 QA 가 있으면 거절 | `updateId` |
| `list_test_suites` | `qa:read` | 테스트 스위트(시나리오) 목록 — 중요도·사전조건·예상결과 포함 | `projectId` |
| `list_test_cases` | `qa:read` | 테스트 케이스 목록(스텝 포함, 스위트 안 순서), 스위트·제목으로 거르기 | `projectId` `suiteId?` `text?` `limit?` `offset?` |
| `list_test_case_runs` | `qa:read` | 케이스가 들어간 런별 결과 (최신 런부터) | `caseId` |
| `list_test_case_last_results` | `qa:read` | 케이스별 최근 런 결과·마지막 수행 시각 (목록 화면의 최근 결과) | `projectId` |
| `create_test_suite` | `qa:write` | 테스트 스위트(시나리오) 생성 | `projectId` `name` `code?` `category?` `priority?` `precondition?` `expectedResult?` `platforms?` |
| `update_test_suite` | `qa:write` | 스위트 수정 (보낸 항목만, `""` 은 지움) | `suiteId` `name?` `priority?` `precondition?` `expectedResult?` 등 |
| `reorder_suite_cases` | `qa:write` | 스위트 안 케이스 순서 변경 (소속 케이스 id 전부를 새 순서대로) | `suiteId` `caseIds[]` |
| `delete_test_suite` | `qa:write` | 스위트 삭제 (소속 케이스는 미분류로) | `suiteId` |
| `create_test_cases` | `qa:write` | 테스트 케이스 일괄 등록 (한 번에 최대 50건) | `projectId` `cases[]` `suiteId?` |
| `update_test_case` | `qa:write` | 테스트 케이스 수정 (보낸 항목만). 수정 이력이 남고, 수행 내용을 바꾸면 진행 중인 런의 결과가 초기화됨 | `caseId` `title?` `precondition?` `steps?` `priority?` `suiteId?` |
| `delete_test_case` | `qa:write` | 테스트 케이스 삭제 (런 기록은 남음) | `caseId` |
| `list_test_runs` | `qa:read` | 테스트 런 목록과 결과 집계 | `updateId` 또는 `projectId` |
| `get_test_run` | `qa:read` | 런 상세(시나리오 중요도·사전조건·예상결과, 실행 항목별 결과·메모·연결 QA) | `runId` `result?` |
| `create_test_run` | `qa:write` | 업데이트에 테스트 런 생성 (런 안 순서 = `caseIds` 순서) | `updateId` `name` `caseIds[]` `platforms?` |
| `record_test_result` | `qa:write` | 실행 항목에 결과·메모·QA 연결 기록. 정·부 담당자의 칸이 따로 있음 | `runCaseId` `result?` `note?` `qaItemId?` `role?` |
| `update_test_run_suite` | `qa:write` | 런 시나리오의 담당자·확인자·상태·결과·날짜·비고 수정. 새로 지정된 사람에게 알림이 감 | `runSuiteId` `ownerMainId?` `platform?` 등 |
| `close_test_run` | `qa:write` | 런 종료 / 다시 열기 | `runId` `closed?` |
| `duplicate_test_run` | `qa:write` | 런을 복제 (결과·메모 유지는 선택, 기본은 유지. 복제본은 열린 상태) | `runId` `name?` `keepResults?` |
| `delete_test_run` | `qa:write` | 런 삭제 (실행 항목·결과 함께 삭제) | `runId` |

- `search_qa` 의 `mine=true` 는 내가 테스터이거나 담당자인 QA 만 돌려줍니다.
- `create_qa` 의 `priority` 기본값은 `medium`, `status` 기본값은 `needs_fix` 입니다. `createGithubIssue=true` 면 프로젝트에 연결된 GitHub repo 에 이슈도 만듭니다.
- `add_comment` 의 `mentionMemberIds`(최대 20명)는 `list_members` 로 찾은 id 를 넘깁니다. 존재하지 않거나 비활성인 id 가 하나라도 있으면 댓글을 등록하지 않고 오류를 돌려줍니다. 본문에 `@이름` 이 없으면 앞에 자동으로 붙습니다. 알림은 웹과 같은 경로라, 작성자 본인 · 그 QA 의 테스터·담당자 · 부모 댓글 작성자에게는 멘션 알림 대신 댓글·답글 알림이 갑니다.
- 스위트는 통합테스트 시나리오입니다. `priority` 는 TC 와 같은 `P0` · `P1` · `P2`, `precondition` 은 소속 케이스 모두에 앞서 적용되는 공통 사전조건입니다(케이스의 `precondition` 은 그 케이스만의 조건). 런을 만들 때 시나리오의 중요도·사전조건·예상결과도 런에 복사됩니다.
- 새로 만들거나 다른 스위트로 옮긴 케이스는 그 스위트의 맨 뒤에 놓입니다.
- 테스트 케이스의 스텝은 `{action, expected}` 목록입니다. `update_test_case` 에 `steps` 를 보내면 스텝 전체가 바뀌고, 화면에서 스텝에 붙인 참고 이미지는 사라집니다.
- `update_test_case` 로 제목 · 사전 조건 · 테스트 데이터 · 스텝을 바꾸면, 종료되지 않은 런에 들어 있는 그 케이스의 결과 · 메모가 미수행으로 초기화되고 내용도 새 것으로 바뀝니다. 응답의 `resetRuns` · `resetItems` 가 초기화한 런 수와 실행 항목 수입니다. 수정 내역은 케이스 상세의 「변경 이력」에 남습니다.
- `duplicate_test_run` · `duplicate_update` 로 만든 런의 케이스는 지금의 TC 내용으로 채워지고, 원본 런 이후 수행 내용이 바뀐 케이스는 결과를 유지해도 미수행으로 시작합니다.
- 플로우 `graph` 는 `{nodes, edges}` 전체를 보내며 보낸 내용으로 통째로 바뀝니다. 노드 종류는 `start` · `end` · `screen` · `action` · `decision` 이고 `start` 와 `end` 가 하나 이상 있어야 합니다. `position` 을 빼면 왼쪽에서 오른쪽으로 자동 배치합니다. 노드 id 를 그대로 두면 화면에서 붙인 이미지가 유지됩니다. 그래프가 바뀌면 그 플로우에서 만든 케이스에 "원본 변경" 표시가 붙습니다.
- QA 의 `testCaseId` 는 그 QA 가 나온 테스트 케이스입니다 (그냥 등록한 QA 는 null). 웹의 흐름과 같게 쓰려면:
  - 런에서 FAIL → `create_qa`(`testCaseId`=항목의 `caseId`) → `record_test_result`(`qaItemId`) 로 연결
  - QA 재확인 런 → `search_qa` 로 원하는 상태의 QA 를 찾아 `testCaseId` 를 중복 없이 모아 `create_test_run` 의 `caseIds` 로
  - 결과 기록 뒤 → `search_qa`(`testCaseId`) 로 같은 테스트 케이스의 QA 를 보고, PASS 면 수정완료·추가확인필요 → 확인완료, FAIL 이면 수정완료·확인완료 → 수정필요 를 사용자에게 제안한 뒤 동의하면 `update_qa`
- `record_test_result` 의 `result` 는 `PENDING` · `PASS` · `FAIL` · `BLOCKED` · `SKIP`, `create_test_run` 의 `platforms` 는 `PC` · `ANDROID` · `IOS` 입니다. 플랫폼을 여러 개 주면 케이스마다 플랫폼별 실행 항목이 생깁니다. 케이스마다 다른 OS를 지정하거나 이전 런 구성을 불러오는 것, 시나리오 순서·분기와 담당자를 정해 런을 만드는 것은 웹에서만 됩니다. 분기가 있는 런은 `get_test_run` 에서 같은 시나리오가 케이스마다 하나씩 나오고 `branchLabel` 이 케이스 이름입니다.
- 담당자(정)는 시나리오 × OS마다 있습니다. `update_test_run_suite` 에 `ownerMainId` 만 보내면 그 시나리오의 모든 OS에, `platform`(`PC` · `ANDROID` · `IOS` · `COMMON`)을 함께 보내면 그 OS에만 지정합니다. `COMMON` 은 OS 구분 없는 항목입니다. 응답의 `owners` 가 OS별 담당자이고, `ownerMainId` 는 모든 OS의 담당자가 같을 때만 값이 있습니다.
- 실행 항목의 `result` 는 담당자(정) 결과 `mainResult` 와 담당자(부) 결과 `sub.result` 를 합친 값입니다. `note` · `executedBy` · `executedAt` 은 정의 칸, `sub` 는 부의 칸입니다. `record_test_result` 의 `role`(`MAIN` · `SUB`)을 생략하면 기록하는 사람이 그 OS의 정이 아닌 부담당자일 때만 부의 칸에 남습니다.
- 종료된 런에는 `record_test_result` 와 `update_test_run_suite` 를 쓸 수 없습니다. `close_test_run` 에 `closed=false` 를 보내 다시 연 뒤 쓰세요.
- 스텝·노드의 이미지는 MCP 로 넣을 수 없습니다(보내도 무시).
- 도구 오류는 사람이 읽을 수 있는 메시지(`isError: true`)로 돌아옵니다. 기존 API 의 권한 규칙이 그대로 적용됩니다.
- MCP 로 작성한 QA·댓글에 별도 표시는 없습니다. 요청은 API 감사 로그에 남습니다.

## 2. 연결 방법

연결할 때마다 **동의 화면**이 뜹니다(자동 승인 없음). 같은 도구를 다시 추가해도 마찬가지입니다. 로그인이 안 되어 있으면 로그인 후 동의 화면으로 돌아옵니다.

### Claude Code

설정 > MCP 의 서버 주소를 복사해(`{APP_PUBLIC_BASE_URL}/api/mcp`) 터미널에서 실행합니다.

```bash
claude mcp add --transport http qa-manager <serverUrl>
# 로컬 개발 예: claude mcp add --transport http qa-manager http://localhost:8080/api/mcp
```

그다음 Claude Code 안에서 `/mcp` 를 열어 `qa-manager` 를 선택하고 인증을 진행합니다. 브라우저에 QA Manager 동의 화면이 열리면 **허용**을 누릅니다. 로컬 loopback(`http://localhost`, `http://127.0.0.1`)은 http 로도 동작합니다.

### Claude 웹 · 데스크톱 (커스텀 커넥터)

설정 > 커넥터 > 커스텀 커넥터 추가에 서버 주소를 붙여넣고, 열리는 동의 화면에서 **허용**을 누릅니다. **공개 HTTPS 주소가 필요**합니다(localhost · http 불가).

> claude.ai 웹 커넥터로의 실제 연결은 **배포 후 확인 예정**입니다. 운영 공개 전환은 운영 담당이 진행하며 아직 검증하지 않았습니다.

### 그 외 AI 도구

원격 MCP 서버(Streamable HTTP)와 OAuth 2.1(동적 클라이언트 등록 + PKCE)을 지원하는 도구라면 서버 주소를 MCP 서버 URL 로 등록하면 됩니다. 인증은 도구가 자동으로 시작합니다. 단 `redirect_uri` 가 `MCP_ALLOWED_REDIRECT_HOSTS` 에 맞아야 하므로, 다른 도구는 운영자가 그 도구의 콜백 주소(`host/path`)를 추가해야 합니다(loopback 은 항상 허용).

### 연결 확인 · 해제

**설정 > MCP** 에서 내가 연결한 앱 목록(앱 이름 · 범위 · 연결일 · 마지막 사용)을 보고, **연결 해제**로 즉시 끊을 수 있습니다. 목록에는 아직 쓸 수 있는 연결만 나옵니다(해제 · 만료되었거나 이후 비밀번호 변경으로 무효가 된 연결은 빠짐). `MCP_ENABLED=false` 여도 목록과 해제는 동작합니다. 해제하면 그 앱의 다음 호출은 인증 오류가 됩니다. 동적 등록 특성상 같은 도구도 추가할 때마다 새 연결이 되므로 같은 이름이 여러 줄 보일 수 있습니다 — 연결일 · 마지막 사용으로 구분해 안 쓰는 것을 해제하세요. 같은 클라이언트로 다시 동의하면 이전 연결은 자동으로 폐기됩니다.

### 클라이언트 요구사항

- 엔드포인트는 정확히 `/api/mcp` (끝에 `/` 없음), **POST 만** 지원합니다.
- 요청에 `Accept: application/json, text/event-stream` 헤더를 보내야 합니다.
- 토큰은 `Authorization: Bearer qam_at_…` 로 보냅니다. 기존 로그인 JWT 로는 `/api/mcp` 를 쓸 수 없고, MCP 토큰으로는 `/api/mcp` 외 API 를 쓸 수 없습니다.

## 3. 환경변수

`.env`(또는 `docker-compose.yml` 의 backend `environment`)에 설정합니다. `.env.example` 에 항목이 있습니다.

| 키 | 기본값 | 설명 |
|---|---|---|
| `MCP_ENABLED` | `false` | `false` 면 MCP · OAuth 경로 전부 404 (로그인 쿠키용 `/api/mcp/info`, `/api/mcp/connections` 제외). 설정 > MCP 는 서버 주소 · 연결 방법 대신 "비활성" 안내와 연결된 앱 목록(해제 가능)을 표시 |
| `APP_PUBLIC_BASE_URL` | `http://localhost:8080` (docker compose: `http://localhost:8357`) | 외부(브라우저 · AI 도구)에서 보이는 백엔드 주소. OAuth issuer 이자 MCP 주소(`{값}/api/mcp`)의 기준. **실제 접속 주소와 정확히 같아야 함** |
| `APP_FRONTEND_BASE_URL` | `http://localhost:3000` (docker compose: `http://localhost:3247`) | 동의 화면(`/oauth/consent`)이 있는 프론트 주소. 같은 도메인이면 위와 같은 값 |
| `MCP_ALLOWED_REDIRECT_HOSTS` | `claude.ai/api/mcp/auth_callback,claude.com/api/mcp/auth_callback` | `redirect_uri` 허용 목록(콤마 구분). 항목은 `host`(그 호스트의 `https` 주소는 경로 무관) 또는 `host/path`(그 `https` 주소만 — 호스트 · 경로 완전 일치, 쿼리 없음). 기본값은 Claude 콜백 주소 두 개. loopback(`http://localhost`, `http://127.0.0.1`, 포트 무관)은 항상 허용 |
| `MCP_REFRESH_IDLE_DAYS` | `30` | 리프레시 토큰 미사용 만료(일) |
| `MCP_CONNECTION_MAX_DAYS` | `90` | 연결 절대 수명(일) — 계속 써도 이 기간이 지나면 다시 연결 |

### 토큰 · 코드 수명

| 대상 | 수명 |
|---|---|
| 액세스 토큰 (`qam_at_…`) | 1시간 |
| 리프레시 토큰 (`qam_rt_…`) | 미사용 30일 (`MCP_REFRESH_IDLE_DAYS`), 사용할 때마다 회전 |
| 연결 | 절대 90일 (`MCP_CONNECTION_MAX_DAYS`) |
| 인가 요청(동의 대기) | 10분 |
| 인가 코드 | 60초, 1회용 |

토큰은 256비트 난수이며 DB 에는 SHA-256 해시만 저장합니다. PKCE 는 `S256` 만, 클라이언트는 공개 클라이언트(`token_endpoint_auth_method=none`)만 받습니다.

## 4. 연결이 끊기는 조건

다음 중 하나면 그 연결은 더 이상 쓸 수 없고, 사용자가 AI 도구에서 다시 연결해야 합니다.

- 사용자가 설정 > MCP 에서 해제
- 리프레시 토큰이 미사용 30일을 넘김 / 연결 후 90일이 지남
- 이미 사용한 리프레시 토큰이 다시 제출됨(탈취 의심) — 그 연결 전체 폐기
- 멤버가 비활성화(삭제)됨
- 멤버의 비밀번호가 변경 · 초기화됨(연결 이후 비밀번호가 바뀌면 그 연결은 거부)

**임시 비밀번호 상태인 멤버**는 연결할 수 없습니다. 기존 흐름대로 설정 > 내 계정으로 이동해 비밀번호를 바꾼 뒤, AI 도구에서 연결을 다시 시도하세요(대기 중이던 동의 요청은 10분 뒤 만료).

IP 조건부 OTP 와의 관계는 [SECURITY_IP_OTP_LOGIN.md](SECURITY_IP_OTP_LOGIN.md) 의 "MCP 연결 예외"를 보세요.

## 5. 공개 전환 전 체크리스트

운영 서버에서 켜기 전에 확인합니다.

- [ ] **HTTPS** — 공개 HTTPS 주소로 서비스. claude.ai 커넥터는 https 만 연결됨
- [ ] `APP_PUBLIC_BASE_URL` 이 사용자가 실제로 접속하는 주소와 정확히 일치(스킴 · 호스트 · 포트, 끝 `/` 없음). `APP_FRONTEND_BASE_URL` 도 확인
- [ ] nginx 에 `location /.well-known/oauth-` 와 `location = /api/mcp`(`proxy_buffering off`) 규칙 추가 — [nginx.example.conf](nginx.example.conf) 참고. 이 두 규칙이 없으면 AI 도구가 메타데이터를 못 찾거나 응답이 끊김
- [ ] nginx 의 `location = /api/mcp` 안에 공통 프록시 헤더(`Host`, `X-Real-IP`, `X-Forwarded-For`, `Forwarded ""`, `X-Forwarded-Proto`, `X-Forwarded-Host`)가 모두 다시 적혀 있는지 확인 — location 에 `proxy_set_header` 가 하나라도 있으면 server 수준 헤더가 상속되지 않아, 클라이언트가 보낸 `X-Forwarded-For` 로 감사 로그 IP 를 위조할 수 있음
- [ ] **공개 범위** — 밖에서 열려야 하는 것은 AI 도구 서버가 호출하는 `/.well-known/oauth-*`, `/api/oauth/register`, `/api/oauth/token`, `/api/oauth/revoke`, `/api/mcp` 뿐. [nginx.example.conf](nginx.example.conf) 는 나머지(로그인, 일반 API, Swagger, Actuator, 동의 화면)를 사내 대역으로 제한함 — 이 경우 **연결 승인(브라우저 로그인 → 허용)은 사내망/VPN 에서** 해야 하고, 밖에서 승인하게 하려면 로그인·동의 경로도 열고 로그인 IP OTP 를 켤 것. DB 포트(`DB_BIND_HOST`)도 닫혀 있는지 확인
- [ ] `SECURITY_TRUSTED_PROXIES` — 등록 · 인가 · 토큰 · 폐기 엔드포인트의 IP 속도 제한과 OTP 신뢰 IP 판정이 실제 클라이언트 IP 를 보도록, nginx 주소만 담았는지 확인 ([DEPLOYMENT.md](DEPLOYMENT.md) 체크리스트). **nginx 가 다른 호스트에 있는데 이 값을 비워 두면** 백엔드는 모든 요청을 nginx 주소에서 온 것으로 보므로, 모든 클라이언트가 속도 제한 버킷 하나를 같이 쓰게 됨(한 명이 한도를 채우면 전원이 429)
- [ ] `MCP_ALLOWED_REDIRECT_HOSTS` — 쓸 AI 도구의 콜백 주소만 남기기(기본 `claude.ai/api/mcp/auth_callback,claude.com/api/mcp/auth_callback`). 임의 사이트가 "Claude" 를 사칭해 동의를 받아내거나, 허용 호스트의 다른 경로로 인가 코드를 보내게 하는 것을 막는 장치. **Claude 가 콜백 주소를 바꾸면 연결이 "허용되지 않은 리다이렉트 주소" 로 실패하므로 운영자가 이 값을 새 주소로 고쳐야 함**
- [ ] Redis 메모리 상한 — 인가 대기 요청 · 인가 코드 · 속도 제한 카운터가 Redis 에 쌓입니다. 배포 규모에 맞게 `maxmemory`(예: `--maxmemory 256mb --maxmemory-policy noeviction`)를 두는 것을 권장합니다(compose 기본 설정에는 없음). 로그아웃한 토큰의 블랙리스트도 같은 Redis 에 있으므로 키를 밀어내는 정책(`volatile-*`, `allkeys-*`)은 쓰지 말고 용량을 넉넉히 잡습니다
- [ ] **실제 클라이언트로 한 번 연결** — 운영에서 `MCP_ENABLED=true` 로 켜기 전에, 같은 설정의 스테이징(또는 운영 주소를 잠시 열어) `claude mcp add --transport http qa-manager <serverUrl>` 로 연결 → 동의 → 도구 호출까지 확인. 동적 등록 · `redirect_uri` 허용 목록이 실제 클라이언트와 맞는지는 테스트로 보장되지 않음
- [ ] `COOKIE_SAME_SITE` 를 `Lax`(기본) 또는 `Strict` 로 유지 — 아래 보안 메모 참고
- [ ] `io.modelcontextprotocol` 로그 레벨이 `OFF` 인지 확인 — 아래 보안 메모 참고
- [ ] `MCP_ENABLED=true` 로 켜고 재기동 → 설정 > MCP 에 서버 주소가 보이는지, `/.well-known/oauth-authorization-server` 가 200 인지 확인

## 6. 보안 메모

- **로깅**: `application.yml` 에서 `io.modelcontextprotocol` 로거를 `OFF` 로 둡니다. MCP SDK 가 요청 본문 · 도구 인자 · 예외 메시지를 로그에 남길 수 있어(DEBUG 는 본문 전체) 의도적으로 끈 것입니다. **운영자는 이 레벨을 낮추지 마세요.** 토큰 · 인가 코드 · `code_verifier` 는 어떤 로그에도 남기지 않는 것이 원칙입니다.
- **`COOKIE_SAME_SITE=None` 을 운영에서 쓰는 경우**: 동의 결정 엔드포인트(`POST /api/oauth/authorize/decision`)의 CSRF 방어는 JSON 콘텐츠 타입 + CORS 사전 요청(preflight)에만 의존하게 됩니다. `Lax` 또는 `Strict` 유지를 권장합니다.
- **토큰 · 폐기 엔드포인트**: `POST /api/oauth/token`, `POST /api/oauth/revoke` 는 쿼리스트링 파라미터가 있으면 거부합니다. 비밀 값(코드, `code_verifier`, 리프레시 토큰)은 폼 본문(`application/x-www-form-urlencoded`)으로만 보내야 합니다.
- **속도 제한 (클라이언트 IP 당, Redis)**: `POST /api/oauth/register` 분당 10회, `GET /api/oauth/authorize` 분당 30회, `POST /api/oauth/token` 분당 60회, `POST /api/oauth/revoke` 분당 60회. 넘으면 429. IPv6 는 주소 하나가 아니라 `/64` 단위로 셉니다. 클라이언트 IP 판정은 `SECURITY_TRUSTED_PROXIES` 에 달려 있습니다(§5).
- **동적 등록 방어**: `client_name` 100자 · `redirect_uris` 5개 이하이며, 허용 목록 밖의 `redirect_uri`, ASCII 가 아닌 문자가 든 주소, 쿼리에 `code` · `state` · `error` · `error_description` 이 이미 있는 주소는 등록 자체를 거부합니다. 만료 토큰과, 등록된 지 30일이 지나도록 연결이 한 건도 만들어지지 않은 클라이언트는 매일 04:30(KST)에 삭제합니다.
- **동의 화면**: 앱 이름은 앱이 스스로 밝힌 값이라 그대로 믿지 않도록 안내하고, 승인 후 이동할 호스트와 전체 주소(쿼리 제외)를 함께 보여 줍니다.
- **CORS**: `/.well-known/oauth-*`, `/api/oauth/register`, `/api/oauth/token`, `/api/oauth/revoke`, `/api/mcp` 만 모든 Origin 을 허용하되 쿠키(자격증명)는 허용하지 않습니다. 나머지 API 의 CORS 는 그대로입니다.

## 7. 알려진 제한

- **claude.ai 웹 커넥터는 공개 HTTPS 가 필요**합니다. 운영 전환은 운영 담당이 진행하며, 실제 연결 검증은 **배포 후 확인 예정(미검증)** 입니다. 로컬 loopback http 는 Claude Code 에서 동작합니다.
- **파일 · 이미지 업로드는 MCP 로 불가**합니다. 첨부가 필요한 작업은 웹에서 하세요.
- 임시 비밀번호 상태의 멤버는 비밀번호를 바꾼 뒤 연결을 다시 시도해야 합니다(§4).
- 도구는 위 24개뿐입니다. 삭제 도구는 없고, QA 수정·상태 변경, 업데이트 수정, 스위트 수정도 없습니다. 이런 작업은 웹에서 하세요.
- 테스트 도구가 추가되기 전에 연결한 앱도 다시 승인하지 않고 새 도구를 씁니다(범위 `qa:read` · `qa:write` 를 그대로 사용).
