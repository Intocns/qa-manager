# REST API 레퍼런스

실행 중인 백엔드에서는 살아있는 문서를 제공합니다:

- Swagger UI: `http://localhost:8080/swagger-ui.html`
- OpenAPI JSON: `http://localhost:8080/v3/api-docs`
- Health: `http://localhost:8080/actuator/health`

> Docker Compose 기본 포트는 `8357` 입니다 (`http://localhost:8357/swagger-ui.html`).

## 인증 정책

- 인증: JWT — **HttpOnly 쿠키**(`qam_access_token` / `qam_refresh_token`) 우선, `Authorization: Bearer` 헤더 병행 지원
- 인증 없이 접근 가능(permitAll): `/api/ping`, `/api/auth/login`, `/api/auth/login/otp/**`, `/api/auth/refresh`, `/api/teams/messages`(봇 JWT 자체 검증), `/actuator/health`, Swagger 3종, MCP OAuth 메타데이터·등록·인가 시작·토큰·폐기(`/.well-known/oauth-*`, `/api/oauth/{register,authorize,token,revoke}`)
- `/api/mcp` 는 위 JWT 가 아니라 **OAuth 액세스 토큰**(`qam_at_…`)으로만 인증 — 아래 "MCP · OAuth" 참고
- 그 외 전 엔드포인트 인증 필요. 세션리스(STATELESS), CSRF 비활성

## 인증 / 내 정보

| 메서드 | 경로 | 설명 |
|---|---|---|
| POST | `/api/auth/login` | 1단계 로그인 — 신뢰 IP 면 즉시 토큰, 아니면 `{otpRequired, challengeId, maskedEmail}` |
| POST | `/api/auth/login/otp/verify` | OTP 코드 검증 → 토큰 발급 (실패 시 `remainingAttempts`) |
| POST | `/api/auth/login/otp/resend` | OTP 재발송 (60초 쿨다운) |
| POST | `/api/auth/refresh` | 리프레시 회전 — 이전 refresh 즉시 블랙리스트 |
| POST | `/api/auth/logout` | access/refresh 블랙리스트 + 쿠키 삭제 |
| GET / PATCH | `/api/me` | 내 프로필 조회 / 이름·아바타 수정 |
| POST | `/api/me/password` | 비밀번호 변경 (현재 비밀번호 확인) |
| GET / PUT | `/api/me/notification-settings` | 알림 종류별 토글 + 방해금지 시간대 |

## 프로젝트

| 메서드 | 경로 | 설명 |
|---|---|---|
| GET | `/api/projects?status=` | 목록 (핀 우선 정렬) |
| GET | `/api/projects/{id}` | 상세 (연결된 GitHub repo 포함) |
| POST / PATCH / DELETE | `/api/projects`, `/{id}` | CRUD (`githubRepos` 배열은 전체 교체 방식) |
| POST | `/api/projects/{id}/pin` | 핀 토글 → `{pinned}` |
| PUT | `/api/projects/order` | 사이드바 순서 저장 (사용자별, 전체 id 배열 `{projectIds}`) → 정렬된 목록. 정렬은 핀 → 개인 순서 → 생성일 desc |

## 업데이트(버전)

| 메서드 | 경로 | 설명 |
|---|---|---|
| GET | `/api/projects/{projectId}/updates` | 프로젝트별 목록 (수동 정렬 순) |
| GET | `/api/updates` | 전체 목록 |
| POST | `/api/projects/{projectId}/updates` | 생성 (맨 위 배치) |
| PUT | `/api/projects/{projectId}/updates/order` | 드래그 재정렬 (전체 id 배열) |
| GET | `/api/projects/{projectId}/updates/pins` | 내가 고정한 업데이트 id 목록 |
| POST | `/api/updates/{id}/pin` | 업데이트 고정 토글 (나에게만) → `{pinned}` |
| GET / PATCH / DELETE | `/api/updates/{id}` | 상세 / 수정 / 삭제 — 미해결(확인완료가 아닌) QA 가 있으면 삭제는 409 (QA 가 함께 지워지므로) |
| POST | `/api/updates/{id}/duplicate` | 새 버전으로 복제 — `moveQaItems`(확인완료가 아닌 QA 를 새 업데이트로 이관, 복제 아님 · QA 이력에 업데이트 이동을 남김) · `copyTestResults`. 테스트 런은 항상 복제하고 케이스는 지금의 TC 내용으로 채움 |
| PATCH | `/api/test-cases/{id}` | 테스트 케이스 수정 — 수정 이력을 남기고, 수행 내용이 바뀌면 진행 중인 런의 결과를 초기화 (응답 `resetRuns` · `resetItems`) |
| GET | `/api/test-cases/{id}/history` | 테스트 케이스 수정 이력 (바뀐 항목 · 초기화한 런 결과), 최신부터 |

## QA 항목

| 메서드 | 경로 | 설명 |
|---|---|---|
| GET | `/api/qa` | 목록 — 필터: `updateId, status, priority, assigneeId, testerId, testCaseId`(같은 TC 에서 나온 QA) |
| GET | `/api/qa/page` | 서버 페이징 (size 10/50/100) |
| GET | `/api/qa/dashboard-stats?mine=` | 대시보드 집계 (상태별/긴급/프로젝트별) |
| GET / POST / PATCH / DELETE | `/api/qa`, `/{id}` | CRUD (생성 시 `createGithubIssue` 옵션, 런에서 FAIL 로 만들 때 `testCaseId`). 응답의 `testCaseId` 는 QA 가 나온 TC(없으면 null), 단건 조회는 `testCase{id,code,title}` 도 채움 |
| GET | `/api/qa/{id}/history` | 필드 단위 변경 이력 |

## 코멘트

| 메서드 | 경로 | 설명 |
|---|---|---|
| GET / POST | `/api/qa/{qaId}/comments` | 목록 / 작성 (`parentId` 답글, `mentionedMemberIds` 멘션) |
| PATCH / DELETE | `/api/comments/{id}` | 본인 코멘트만 수정/삭제 |
| POST | `/api/comments/{id}/reactions` | 이모지 반응 토글 |

## 팀원

| 메서드 | 경로 | 설명 |
|---|---|---|
| GET | `/api/members` | 목록 (한국어 가나다순) |
| GET / POST / PATCH / DELETE | `/api/members`, `/{id}` | CRUD (삭제는 소프트 삭제) |
| POST | `/api/members/{id}/reset-password` | 관리자 비밀번호 초기화 |
| PUT | `/api/members/{id}/email` | 본인 이메일 등록/변경 (+ AAD 매핑 시도) |
| PUT | `/api/members/{id}/teams-notify` | Teams 수신 마스터 토글 |
| POST | `/api/members/{id}/teams-test` | Teams 발송 6단계 진단 + 테스트 메시지 |

## 알림

| 메서드 | 경로 | 설명 |
|---|---|---|
| GET | `/api/notifications` | 내 알림 목록 — 항목마다 `title`(QA 제목 또는 테스트 런 이름, 구버전 알림은 null) + `message`(본문) + 이동할 `qaItemId` / `testRunId` |
| GET | `/api/notifications/unread-count` | 안읽음 개수 |
| PATCH | `/api/notifications/{id}/read` | 읽음 처리 |
| PATCH | `/api/notifications/read-all` | 전체 읽음 |
| GET | `/api/notifications/stream` | **SSE 구독** (`text/event-stream`, 타임아웃 30분). 접속 직후 `connected` 이벤트, 이후 `notification` 이벤트(알림 JSON). 25초마다 `:keep-alive` 코멘트 |

## 파일

| 메서드 | 경로 | 설명 |
|---|---|---|
| POST | `/api/files/presigned` | S3 presigned PUT URL 발급 — `{key, uploadUrl, publicUrl, expiresInSeconds}` |

purpose: `qa_image` · `comment_image` · `avatar`. 이미지 5종 + PDF(아바타 제외), 기본 100MB 제한.

## GitHub 연동

| 메서드 | 경로 | 설명 |
|---|---|---|
| GET | `/api/github/app` | 연동 상태 (`configured`, `appSlug`, `installUrl`) |
| POST | `/api/github/app/manifest` | Manifest + GitHub 앱 생성 targetUrl 반환 |
| POST | `/api/github/app/conversion` | GitHub `code` → 앱 자격증명 교환·저장 |
| DELETE | `/api/github/app` | 연동 해제 |
| GET | `/api/github/repos` | 설치된 repo 목록 |
| GET | `/api/github/qa/{qaId}/commits` | 연결 이슈를 참조한 커밋 목록 |

## MCP · OAuth

`MCP_ENABLED=false`(기본) 이면 `/api/mcp`(정확히), `/api/oauth/**`, `/.well-known/oauth-*` 는 404. 로그인 쿠키로 쓰는 `/api/mcp/info`, `/api/mcp/connections` 는 꺼져 있어도 동작한다. 상세: [MCP_INTEGRATION.md](MCP_INTEGRATION.md)

| 메서드 | 경로 | 인증 | 설명 |
|---|---|---|---|
| POST | `/api/mcp` | OAuth 액세스 토큰 | MCP Streamable HTTP (끝 `/` 없음, `Accept: application/json, text/event-stream`). 토큰 없음/무효면 401 + `WWW-Authenticate: Bearer resource_metadata=…` |
| GET | `/.well-known/oauth-protected-resource/api/mcp` | 없음 | RFC 9728 보호 리소스 메타데이터 |
| GET | `/.well-known/oauth-authorization-server` | 없음 | RFC 8414 인가 서버 메타데이터 |
| POST | `/api/oauth/register` | 없음 (IP 당 분당 10회) | RFC 7591 동적 클라이언트 등록 (공개 클라이언트만) |
| GET | `/api/oauth/authorize` | 없음 (IP 당 분당 30회) | 요청 검증 후 프론트 동의 화면으로 302. PKCE `S256` 필수 |
| GET | `/api/oauth/authorize/pending/{id}` | 로그인 쿠키 | 동의 화면이 표시할 정보 (클라이언트 이름, 요청 범위, 리다이렉트 호스트, 쿼리를 뺀 리다이렉트 주소 `redirectUri`) |
| POST | `/api/oauth/authorize/decision` | 로그인 쿠키 | 허용/거부 → 리다이렉트할 URL 응답 |
| POST | `/api/oauth/token` | 없음 (PKCE · 리프레시 토큰이 증명, IP 당 분당 60회) | 코드 교환 / 리프레시. 파라미터는 폼 본문으로만 (쿼리스트링은 거부) |
| POST | `/api/oauth/revoke` | 없음 (IP 당 분당 60회) | RFC 7009 토큰 폐기 (모르는 토큰이어도 200). 폼 본문으로만 |
| GET | `/api/mcp/info` | 로그인 쿠키 | 설정 > MCP 용 `{enabled, serverUrl}` (`MCP_ENABLED=false` 여도 응답) |
| GET | `/api/mcp/connections` | 로그인 쿠키 | 내 연결 중 아직 쓸 수 있는 것 (해제 · 만료 · 이후 비밀번호 변경으로 무효가 된 연결 제외) |
| DELETE | `/api/mcp/connections/{id}` | 로그인 쿠키 | 내 연결 해제 (204) |

## 기타

| 메서드 | 경로 | 설명 |
|---|---|---|
| POST | `/api/teams/messages` | Teams Bot Framework 웹훅 (봇 JWT 서명 검증) |
| GET | `/api/ping` | 헬스체크 |
| GET | `/api/build` | 지금 응답한 백엔드의 빌드 `{number, commit, deployedAt}` — 기록이 없으면 204 |
| GET | `/api/patch-notes` | 패치노트 목록 (최신순) |
| POST · PUT · DELETE | `/api/patch-notes` · `/api/patch-notes/{id}` | 패치노트 작성·수정·삭제 — 관리자만 (`{title, content, buildNumber}`) |

### 통합 검색

| 메서드 | 경로 | 설명 |
|---|---|---|
| GET | `/api/search?q=&types=&projectId=&page=&size=` | QA·코멘트·프로젝트·업데이트·테스트 케이스 검색. `types` 는 `qa,comment,project,update,test_case` 콤마 구분(없으면 전체), `size` 최대 50. 응답: `{ query, total, counts{종류별}, items[{ type, id, title, snippet, projectId, projectName, updateId, qaItemId, status, updatedAt }], page, size }`. `#123`/`123` 은 그 번호의 QA 를 맨 앞에 |
| GET | `/api/search/status` | 인덱스 현황 `{ indexed{종류별}, source{종류별}, total, lastReindexAt, lastReindexMs, lastTrigger, running }` (관리자) |
| POST | `/api/search/check` | 원본과 대조 → `{ checkedAt, ok, issues, byType{ source, indexed, missing, orphan, stale, sample* } }` (관리자, 읽기 전용) |
| POST | `/api/search/repair` | 검사 불일치(누락·내용 변경은 다시 쓰고 고아는 삭제)만 고친 뒤 다시 검사한 결과 (관리자) |
| POST | `/api/search/reindex` | 인덱스 전체 재생성 → 현황 (관리자). 진행 중이면 409 |
