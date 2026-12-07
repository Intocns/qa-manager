# MCP 도구 확장 — 업데이트 생성, 테스트 케이스·플로우·런

기준 설계: [2026-12-07-mcp-oauth-design.md](2026-12-07-mcp-oauth-design.md). 그 문서의 "테스트 케이스·테스트 런은 MCP 도구에서 제외" 결정을 이 문서가 바꾼다.

## 목적

AI 도구로 QA 뿐 아니라 테스트 준비와 실행 기록까지 하게 한다. 예: 기획서로 테스트 케이스 만들기, 화면 흐름도(플로우) 그리기, 업데이트를 만들고 런을 열기, 런 결과를 기록하고 실패 항목을 QA 로 연결하기.

## 범위

- 넣는 것 (15개): `create_update`, 스위트 `list_test_suites` · `create_test_suite`, 케이스 `list_test_cases` · `create_test_cases` · `update_test_case`, 플로우 `list_test_flows` · `get_test_flow` · `create_test_flow` · `update_test_flow`, 런 `list_test_runs` · `get_test_run` · `create_test_run` · `record_test_result` · `close_test_run`.
- 넣지 않는 것: 모든 삭제, 업데이트 수정·순서 변경, 스위트 수정, 이미지 첨부. 되돌릴 수 없거나 요청에 없던 작업이다.

## 접근

검토한 방법:

1. **기존 서비스를 얇게 감싼다 (채택)** — `TestingService` · `ProjectUpdateService` 가 웹 API 와 같은 규칙으로 이미 동작한다. 도구는 입력 검증과 형식 고정만 맡는다.
2. 도구 전용 서비스를 새로 만든다 — 규칙이 두 군데로 갈라져 웹과 어긋날 위험이 있고 얻는 것이 없다.
3. 범용 "API 호출" 도구 하나 — 삭제까지 열리고 AI 가 쓰기 어렵다.

## 결정

- **범위(scope)는 기존 `qa:read` · `qa:write` 를 쓴다.** 이미 연결한 앱은 다시 승인하지 않고 새 도구를 쓴다. 동의 화면 문구에 테스트를 추가한다.
- **권한 구분 없음.** 웹에서 멤버 누구나 쓰는 기능이다.
- **스텝·그래프 형식은 도구가 고정한다.** 백엔드는 이 JSON 을 검증 없이 저장하고 화면이 그대로 읽으므로, 도구가 `{action, expected}` 와 `{nodes, edges}` 형식만 만들어 넘긴다. 모르는 필드는 버린다.
- **이미지 주소는 받지 않는다.** 화면에서 올린 파일만 쓰는 값이다. 플로우 수정 시 id 가 같은 노드의 기존 이미지는 이어받는다. 케이스 스텝 수정은 전체 교체라 이미지가 사라진다(도구 설명에 명시).
- **플로우 좌표가 빠지면 자동 배치한다.** 화면이 왼쪽→오른쪽 연결이라 시작에서의 거리를 열로, 같은 열 안 순서를 행으로 놓는다.
- **한 번에 다루는 양 제한:** 케이스 등록 50건, 스텝 50개, 노드 200개, 연결선 400개, 런의 케이스 500개.
- **`create_test_cases` 는 전부 검증한 뒤 등록한다.** 하나라도 틀리면 아무것도 등록하지 않는다.

## 구현 위치

- `backend/.../mcp/tools/TestingToolsConfig.java` — 도구 15개 (`FunctionalTool` 로 정의)
- `TestingToolInputs.java` — 스텝·그래프 검증과 자동 배치
- `McpToolArgs.java` — 객체·객체 배열·문자열 배열 인자 읽기 추가
- 테스트: `TestingToolsTest.java`, `McpToolRegistryTest.java`(도구 24개)
- 문서: `docs/MCP_INTEGRATION.md` 도구 표, 동의 화면 문구(`frontend/i18n/locales/*/mcp.json`)

## 남는 것

- 종료된 런에도 결과 기록이 된다(웹 API 와 같은 동작).
- 런 생성 시 다른 프로젝트의 케이스도 받는다(웹 API 와 같은 동작).
