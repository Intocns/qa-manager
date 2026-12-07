# MCP 서버 + OAuth 연결 + MCP 설정 페이지 — 설계

- 작성일: 2026-12-07
- 상태: 승인 대기
- 표기: **[결정]** 은 요청자가 정한 것, **[제안]** 은 작성자가 채운 것(요청자가 바꿀 수 있음), **[빌더]** 는 구현자가 정할 것.

## 1. 의도

QA Manager 멤버가 Claude 같은 AI 도구를 **자기 계정으로** QA Manager 에 연결해, 대화 안에서 QA 를 조회·등록하고 댓글을 읽고 쓰고 멘션할 수 있게 한다. 웹 화면을 열지 않고도 "내 담당 QA 보여줘", "이 버그 QA 로 등록하고 김OO 멘션해줘" 가 되는 것이 목표다.

## 2. 목표 / 비목표 / 실패 조건

### 목표 **[결정]**

1. QA Manager 가 MCP 서버가 된다 (백엔드 내장).
2. AI 도구에서 할 수 있는 일: QA 조회, QA 등록, 댓글 조회, 댓글 등록, 댓글 멘션.
3. 접근 범위는 **웹과 동일** — 연결한 멤버가 웹에서 볼 수 있는 모든 프로젝트·QA. 프로젝트 소속 개념을 새로 만들지 않는다.
4. 인증은 **OAuth** — AI 도구에 주소만 넣으면 브라우저로 QA Manager 로그인·동의를 거쳐 연결된다. claude.ai 웹 커넥터에서도 동작해야 한다.
5. 설정에 **MCP 페이지**(`/settings/mcp`)를 추가한다.

### 비목표 **[제안]**

- QA 수정·삭제·상태 변경, 댓글 수정·삭제, 이모지 반응, 이미지 첨부, 테스트 케이스·테스트 런, 관리자 기능은 MCP 도구로 제공하지 않는다 (요청 범위가 조회·등록·댓글·멘션).
- 개인 액세스 토큰(붙여넣는 토큰) 방식은 만들지 않는다.
- 운영 환경을 공개 HTTPS 로 전환하는 작업(도메인·인증서·방화벽).
- Client ID Metadata Document(CIMD) 방식 클라이언트 등록은 만들지 않는다 (서버가 임의 URL 을 가져와야 해 SSRF 표면이 생김). 동적 클라이언트 등록(DCR)만 지원한다.
- 관리자가 다른 멤버의 연결을 조회·해제하는 화면은 만들지 않는다 (계정 비활성화·비밀번호 초기화로 끊을 수 있음 — 5.4).
- 프로젝트별 접근 제한.

### 실패 조건 (동작해도 실패로 보는 것)

- AI 도구가 한 행동이 연결한 멤버가 아닌 다른 사람·시스템 이름으로 남는다.
- MCP 로 한 등록·댓글·멘션이 웹에서 한 것과 다르게 처리된다 (알림 누락, 변경 이력 누락, 검색 색인 누락, GitHub 연동 누락).
- 탈퇴(soft delete)했거나 비밀번호가 바뀐 멤버의 연결이 계속 살아 있다.
- 토큰·인가 코드가 평문으로 DB·로그에 남는다.

## 3. 현재 구조와 제약

- 백엔드: Spring Boot 4.0.6 / Java 25 / Spring Security 7, 무상태(STATELESS). 인증은 `JwtAuthenticationFilter` 가 `Authorization: Bearer` 또는 HttpOnly 쿠키의 자체 JWT 를 읽어 `AuthPrincipal` 을 세운다. 서비스 계층은 `CurrentUser.getIdOrThrow()` 로 현재 멤버를 얻는다.
- 임시 비밀번호 상태 계정은 `PasswordResetGuardInterceptor` 가 허용 목록 외 API 를 막는다. 비밀번호 변경 이전에 발급된 JWT 는 거부된다.
- 로그인은 Nuxt 화면(`/auth/login`, IP 조건부 이메일 OTP 포함). 로그인 후 `safeRedirect` 가 내부 경로로만 돌려보낸다.
- 멘션: 댓글 본문에는 `@이름` 텍스트가 들어가고, 알림 대상은 요청의 `mentionedMemberIds` 로 정해진다 (`QaCommentService`).
- 프로젝트 소속 테이블은 없다. 로그인한 멤버는 모든 프로젝트·QA 에 접근한다.
- 운영 nginx 는 `/api/`, swagger, actuator 만 백엔드로 보내고 나머지는 프론트(Nuxt)로 보낸다 (`docs/nginx.example.conf`).
- 프론트 설정 화면은 `layouts/settings.vue` 의 메뉴 그룹(사용자 / 앱 / 관리자) + `pages/settings/*.vue`. 문구는 `i18n/locales/{ko,en}`. 데모 빌드는 `app/demo/` 의 mock 백엔드를 쓴다.
- 요청 감사 로그: `RequestLoggingFilter` → `api_request_log`.
- **외부 제약**: claude.ai 웹 커넥터와 Claude Desktop 의 커넥터 추가는 Anthropic 서버가 MCP 주소로 접속하므로, 운영 QA Manager 가 **공개 인터넷에서 HTTPS 로 접근 가능**해야 한다.
- **배포 전제 [결정]**: 현재 운영은 사내망 전용이지만, 이 기능을 위해 **공개 HTTPS 로 전환한다**. 전환 작업 자체(도메인·인증서·방화벽)는 이 설계 범위 밖이고 운영 담당이 한다. 이 설계는 "인터넷에 노출된다"를 전제로 기본값을 잡는다(5.1, 5.5, 7장).

## 4. 접근 방식

| | 방식 | 장단점 | 결과 |
|---|---|---|---|
| A | 백엔드 내장 + 개인 액세스 토큰 | 가장 작음. claude.ai 웹 커넥터 불가 | 미채택 |
| B | 백엔드 내장 + OAuth | 거의 모든 AI 도구에서 주소만으로 연결. 인가 서버를 만들어야 해 작업량·보안 검토 범위가 큼 | **채택 [결정]** |
| C | 각자 PC 에 설치하는 별도 프로그램(stdio) | 멤버마다 설치·업데이트 필요, 토큰 발급도 결국 필요 | 제외 |

### B 안에서의 구현 선택 **[제안]**

**인가 서버는 백엔드 안에 최소 범위로 직접 구현한다.** Spring Security 7 에 포함된 Authorization Server 는 검토 후 쓰지 않는다.

- 그 동적 클라이언트 등록은 OIDC 방식이고 등록에 사전 발급 토큰(`client.create`)을 요구해, MCP 클라이언트가 기대하는 "사전 토큰 없는 등록"과 맞지 않는다.
- 로그인 모델이 서버 세션·폼 로그인 전제인데, 이 서비스는 무상태 JWT 쿠키 + Nuxt 로그인 화면 + OTP 다.
- 필요한 범위가 좁다: 공개 클라이언트(시크릿 없음) + 인가 코드 + PKCE(S256) + 리프레시 토큰뿐.

**[빌더]** 계획 첫 단계에서 반나절 이내로 Spring Authorization Server 가 위 두 가지(사전 토큰 없는 등록, 기존 JWT 쿠키 로그인 재사용)를 설정만으로 만족하는지 확인한다. 만족하면 그쪽으로 바꾸고 이 문서의 5.2 를 갱신한다. 엔드포인트 경로·동작(5.2 표)과 화면(6)은 어느 쪽이든 같다.

**MCP 프로토콜 계층 [빌더]**: 공식 MCP Java SDK(1.x, Jackson 3 기본)의 서블릿 Streamable HTTP 전송을 1순위로 쓴다. Spring Boot 4 / Jackson 3 과 맞지 않으면 Spring AI 2.x 의 `spring-ai-starter-mcp-server-webmvc`, 그것도 안 되면 필요한 메서드(`initialize`, `tools/list`, `tools/call`, `ping`)만 JSON-RPC 로 직접 구현한다. 어느 쪽이든 도구 핸들러는 요청마다 인증된 멤버를 알아야 한다.

확인 결과: 미채택 — Spring Security 7 의 인가 서버는 RFC 7591 등록을 지원하고 `OAuth2ClientRegistrationAuthenticationProvider.setOpenRegistrationAllowed(true)` 로 사전 토큰 없는 등록도 가능하지만, 로그인 복귀(SavedRequest 세션)·동의 폼 POST 를 자체 엔드포인트에서 처리하는 구조라 무상태 JWT 쿠키 + Nuxt 로그인/동의 화면을 쓰려면 진입점·동의 처리를 코드로 대체해야 하고(설정만으로 불가), 기본 `OAuth2AuthorizationService` 구현이 토큰 원문을 저장해 "SHA-256 해시만 저장"·`qam_at_` 접두사 규칙과도 맞지 않는다.

MCP 계층 확인 결과: 공식 MCP Java SDK `io.modelcontextprotocol.sdk:mcp:2.2.0`(Jackson 3)의 무상태 서블릿 전송(`HttpServletStatelessServerTransport`)을 채택 — Boot 4.0.6 에서 컴파일·기동되고, 컨텍스트 추출기로 요청의 `McpAuth` 를 도구 핸들러에 넘길 수 있으며, 서버 메모리 세션이 없다(전송 단계 오류 본문의 스택 트레이스 노출은 `McpServerConfig` 의 JSON 매퍼 래퍼로 보정).

## 5. 백엔드 설계

새 패키지 `com.qamanager.mcp` (하위: `oauth`, `tools`).

### 5.1 주소와 설정

모든 엔드포인트를 기존 nginx 규칙(`/api/` → 백엔드)에 얹기 위해 `/api` 아래에 둔다. `/.well-known/*` 두 개만 nginx 규칙 추가가 필요하다.

새 환경변수 **[제안]**:

| 키 | 의미 | 로컬 기본값 |
|---|---|---|
| `APP_PUBLIC_BASE_URL` | 브라우저·AI 도구가 보는 백엔드 주소. OAuth issuer 와 MCP resource 주소의 기준 | `http://localhost:8080` |
| `APP_FRONTEND_BASE_URL` | 로그인·동의 화면으로 보낼 프론트 주소 | `http://localhost:3000` |
| `MCP_ENABLED` | false 면 MCP·OAuth 엔드포인트 전부 404, 설정 페이지는 "비활성" 안내. **기본 false** — 공개 노출 기능이라 운영자가 명시적으로 켠다 | `false` (로컬 `.env` 에서 `true`) |
| `MCP_ALLOWED_REDIRECT_HOSTS` | 동적 등록·인가에서 허용할 `redirect_uri` 호스트(콤마 구분). loopback 은 항상 허용 | `claude.ai,claude.com` |
| `MCP_REFRESH_IDLE_DAYS` / `MCP_CONNECTION_MAX_DAYS` | 리프레시 토큰 미사용 만료 / 연결 절대 수명 | `30` / `90` |

> **변경(2026-12-07, 보안 리뷰 M1)**: `MCP_ALLOWED_REDIRECT_HOSTS` 항목은 `host`(그 https 호스트의 모든 경로) 또는 `host/path`(https, 호스트·경로 완전 일치) 둘 다 쓸 수 있고, 기본값은 Claude 콜백 주소 두 개 `claude.ai/api/mcp/auth_callback,claude.com/api/mcp/auth_callback` 로 바꿨다. 호스트 단위 허용은 그 호스트의 아무 경로로 인가 코드를 보낼 수 있게 하므로(보안 리뷰).

운영에서 프론트와 백엔드가 같은 도메인이면 두 URL 은 같은 값이다. `.env.example`, `docker-compose.yml`, `application.yml` 에 추가한다.

### 5.2 엔드포인트

| 경로 | 인증 | 역할 |
|---|---|---|
| `POST/GET/DELETE /api/mcp` | OAuth 액세스 토큰 | MCP Streamable HTTP. 토큰 없거나 무효면 401 + `WWW-Authenticate: Bearer resource_metadata="…"` |
| `GET /.well-known/oauth-protected-resource/api/mcp` | 없음 | RFC 9728. `resource` = `{PUBLIC}/api/mcp`, `authorization_servers` = [`{PUBLIC}`] |
| `GET /.well-known/oauth-authorization-server` | 없음 | RFC 8414. 아래 엔드포인트, `code_challenge_methods_supported: ["S256"]`, `token_endpoint_auth_methods_supported: ["none"]`, `grant_types_supported: ["authorization_code","refresh_token"]`, `scopes_supported` |
| `POST /api/oauth/register` | 없음 (속도 제한) | RFC 7591 동적 등록. 공개 클라이언트만 |
| `GET /api/oauth/authorize` | 브라우저 쿠키(선택) | 요청 검증 후 프론트 동의 화면으로 302 |
| `GET /api/oauth/authorize/pending/{id}` | 로그인 쿠키 | 동의 화면이 표시할 정보(클라이언트 이름, 요청 범위, 리다이렉트 호스트) |
| `POST /api/oauth/authorize/decision` | 로그인 쿠키 | 승인/거부. 응답으로 리다이렉트할 URL 을 준다 |
| `POST /api/oauth/token` | 없음 (PKCE / 리프레시 토큰이 증명) | 코드 교환, 리프레시 |
| `POST /api/oauth/revoke` | 없음 | RFC 7009 |
| `GET /api/mcp/connections` | 로그인 쿠키 | 내 연결 목록 (설정 페이지) |
| `DELETE /api/mcp/connections/{id}` | 로그인 쿠키 | 내 연결 해제 |
| `GET /api/mcp/info` | 로그인 쿠키 | 설정 페이지용: 활성 여부, MCP 주소 |

`SecurityConfig` 의 permitAll 목록에 `/.well-known/oauth-*`, `/api/oauth/register`, `/api/oauth/authorize`, `/api/oauth/token`, `/api/oauth/revoke` 를 추가한다. `/api/mcp` 는 전용 필터가 인증한다(5.4).

### 5.3 인가 흐름

1. AI 도구가 `/api/mcp` 에 토큰 없이 접속 → 401 → 메타데이터 두 개를 읽고 → `/api/oauth/register` 로 자신을 등록.
2. AI 도구가 사용자의 브라우저를 `/api/oauth/authorize?response_type=code&client_id&redirect_uri&code_challenge&code_challenge_method=S256&state&scope&resource` 로 보낸다.
3. 백엔드가 검증한다: 등록된 `client_id`, `redirect_uri` **완전 일치**, `S256` 필수, `resource` 가 있으면 MCP 주소와 일치. `client_id`·`redirect_uri` 가 틀리면 리다이렉트하지 않고 오류 페이지를 보인다. 통과하면 요청을 Redis 에 `pending` 으로 저장(10분)하고 `{FRONTEND}/oauth/consent?request={id}` 로 302.
4. 프론트 동의 화면(6.2): 로그인 안 됐으면 기존 전역 인증 가드가 `/auth/login?redirect=/oauth/consent?request=…` 로 보냈다가 돌아온다(내부 경로라 `safeRedirect` 통과). 임시 비밀번호 상태면 기존 흐름이 `/settings/account` 로 보내며 돌아올 경로를 버린다. 이 경우는 **기존 로그인 흐름을 고치지 않고**, 비밀번호 변경 후 AI 도구에서 연결을 다시 시도하는 것으로 한다 **[제안]** (드문 경우이고, 대기 요청은 10분 뒤 만료).
5. 사용자가 **허용** → `POST /api/oauth/authorize/decision` → 백엔드가 인가 코드(1회용, 60초, Redis)를 만들고 `redirect_uri?code=…&state=…` 를 응답 → 프론트가 그 주소로 이동. **거부** 면 `error=access_denied`.
6. AI 도구가 `/api/oauth/token` 에 `code` + `code_verifier` 로 교환 → 액세스 토큰 + 리프레시 토큰.

같은 멤버·같은 클라이언트라도 **매번 동의 화면을 보인다 [제안]** (자동 승인 없음 — 공개 등록이라 클라이언트 이름을 사칭할 수 있으므로).

### 5.4 토큰과 인증

- **형식**: 불투명 랜덤 문자열(256비트). DB 에는 SHA-256 해시만 저장. 접두사 `qam_at_` / `qam_rt_` 로 로그·유출 탐지에서 구분.
- **수명 [제안]**: 액세스 1시간, 리프레시 30일(사용 시 회전·연장). 이미 사용된 리프레시 토큰이 다시 오면 그 연결 전체를 폐기한다. 사용 중이어도 **연결 후 90일이 지나면 끊고 다시 로그인**하게 한다.
- **IP 조건부 OTP 와의 관계 [제안]**: 연결(동의) 시점에는 기존 로그인을 그대로 거치므로 신뢰 IP 밖이면 OTP 가 요구된다. 그 뒤 AI 도구의 접속은 Anthropic 등 외부 IP 에서 OTP 없이 이뤄진다 — `docs/SECURITY_IP_OTP_LOGIN.md` 가 기각한 "기기 N일 신뢰"와 비슷한 효과이므로, 범위를 QA 조회·등록·댓글로 제한하고 위 90일 절대 수명과 설정 페이지의 즉시 해제로 보완한다. 이 예외를 `docs/SECURITY_IP_OTP_LOGIN.md` 에도 적는다.
- **범위(scope) [제안]**: `qa:read`(조회 도구), `qa:write`(등록·댓글 도구). 요청에 scope 가 없으면 둘 다. 도구 호출 시 범위를 검사한다.
- **`McpTokenAuthenticationFilter`**: `/api/mcp` 요청에서만 동작. 토큰 해시로 연결을 찾고 → 폐기·만료 확인 → 멤버가 활성(soft delete 아님)인지, 임시 비밀번호 상태가 아닌지, 연결 생성 시각이 멤버의 마지막 비밀번호 변경 이후인지 확인 → 기존과 같은 `AuthPrincipal` 을 `SecurityContext` 에 세운다. 그래서 도구가 부르는 기존 서비스의 `CurrentUser` 가 그대로 동작한다. 기존 JWT(쿠키·헤더)로는 `/api/mcp` 를 쓸 수 없고, OAuth 토큰으로는 `/api/mcp` 외 API 를 쓸 수 없다.
- **연결이 끊기는 경우**: 사용자가 설정 페이지에서 해제, 리프레시 만료, 리프레시 재사용 감지, 멤버 비활성화, 비밀번호 변경·초기화.
- `last_used_at` 은 5분에 한 번만 갱신한다.

### 5.5 데이터 (Flyway `V24__mcp_oauth.sql`)

```
mcp_oauth_client
  id, client_id(UNIQUE, 랜덤), client_name, redirect_uris(JSON), created_at, last_used_at

mcp_connection            -- 멤버 × 클라이언트의 승인 1건 = 설정 페이지의 한 줄
  id, member_id(FK), client_id(FK), scopes, created_at, last_used_at, revoked_at

mcp_token
  id, connection_id(FK), type(ACCESS|REFRESH), token_hash(UNIQUE), expires_at, used_at, created_at
```

- `mcp_connection` 은 **동의 1회당 1행** **[제안]**. 동적 등록 특성상 같은 도구도 설치·재추가마다 `client_id` 가 새로 생기므로 (멤버, 클라이언트) 유일 제약을 두지 않고 중복 제거도 하지 않는다. 설정 페이지에는 같은 이름이 여러 줄 보일 수 있고, 연결일·마지막 사용으로 구분해 안 쓰는 것을 해제한다. 같은 `client_id` 로 다시 동의하면 그 멤버의 이전 연결은 폐기하고 새 행을 만든다.
- 인가 요청(pending)과 인가 코드는 Redis 에만 둔다(짧은 수명).
- 동적 등록은 인터넷의 누구나 호출할 수 있으므로: IP 당 분당 10회 제한(Redis), `client_name` 100자·`redirect_uris` 5개 제한, `redirect_uri` 는 **`MCP_ALLOWED_REDIRECT_HOSTS` 에 있는 호스트의 `https://`** 또는 loopback(`http://localhost`, `http://127.0.0.1`, 임의 포트)만 허용 **[제안]**. 허용 목록 밖이면 등록을 거부한다 — 임의 사이트가 "Claude" 를 사칭해 동의를 받아내는 것을 막는다. 다른 AI 도구를 쓰려면 운영자가 호스트를 추가한다.
- 토큰·인가·등록 엔드포인트의 실패(잘못된 코드·토큰)도 IP 당 속도 제한을 건다. 한 번도 연결에 쓰이지 않은 채 30일 지난 클라이언트와 만료 토큰은 매일 정리한다(기존 스케줄 작업 방식 따름).
- loopback 리다이렉트는 RFC 8252 대로 포트 차이를 허용한다(Claude Code 가 임의 포트를 씀).

### 5.6 MCP 도구

서버 이름 `qa-manager`. 모든 도구는 기존 서비스(`ProjectService`, `ProjectUpdateService`, `QaItemService`, `QaCommentService`, `MemberService`)를 그대로 호출해, 알림·변경 이력·검색 색인·GitHub 연동이 웹과 똑같이 일어나게 한다. 응답은 AI 가 읽기 좋은 간결한 JSON 텍스트.

| 도구 | 범위 | 입력 | 동작 |
|---|---|---|---|
| `list_projects` | read | `status?` | 프로젝트 목록 |
| `list_updates` | read | `projectId` | 프로젝트의 업데이트(버전) 목록 — QA 등록에 `updateId` 가 필요 |
| `list_members` | read | `query?` | 활성 멤버 id·이름 (담당자 지정·멘션용) |
| `search_qa` | read | `projectId?`, `updateId?`, `status?`, `priority?`, `mine?`, `page?` | 조건으로 QA 목록(페이지당 20). `mine=true` 면 내가 테스터이거나 담당자인 것 |
| `find_qa_by_text` | read | `keyword`, `page?` | 제목·본문·댓글 텍스트로 QA 찾기 (기존 통합 검색 사용) |
| `get_qa` | read | `qaId` | QA 상세 + 웹 링크 |
| `list_comments` | read | `qaId` | 댓글·답글 (작성자, 본문, 시각) |
| `create_qa` | write | `updateId`, `title`, `description?`, `priority`, `status?`(기본: 수정필요), `category?`, `assignee1Id?`, `assignee2Id?`, `createGithubIssue?` | QA 등록. 테스터는 연결한 멤버 |
| `add_comment` | write | `qaId`, `content`, `parentId?`, `mentionMemberIds?` | 댓글·답글 등록 + 멘션 |

- **멘션 [제안]**: `mentionMemberIds` 의 각 멤버에 대해 본문에 `@이름` 이 없으면 서버가 본문 앞에 붙인다. 기존 `QaCommentService.create` 는 없는·비활성 id 를 조용히 무시하므로, **도구가 호출 전에 id 를 직접 검증**해 하나라도 없으면 등록하지 않고 오류를 돌려준다. 알림은 기존 `mentionedMemberIds` 경로 그대로 — 즉 웹과 같이 작성자 본인, 그 QA 의 테스터·담당자, 부모 댓글 작성자에게는 멘션 알림 대신 댓글·답글 알림이 간다.
- 도구 설명문에 "멘션·담당자 지정 전에 `list_members` 로 id 를 찾을 것"을 적는다.
- `search_qa` **[제안]**: `QaItemService` 를 직접 호출한다(컨트롤러의 페이지 크기 10/50/100 제한과 무관하게 20). 기존 `filterSpec` 에는 "테스터 또는 담당자" 조건이 없으므로 `mine` 을 위해 **Specification 하나만** 추가한다(`tester = 나 OR assignee1 = 나 OR assignee2 = 나`, 나머지 조건과 AND). 그 외 새 쿼리는 만들지 않는다.
- `find_qa_by_text` **[제안]**: 기존 `SearchService`(통합 검색)를 QA·QA 댓글 문서로 한정해 호출하고, 결과를 QA id·제목·일치 부분으로 돌려준다. 키워드 검색을 `search_qa` 에 합치지 않는 이유는 색인과 결과 형태가 다르기 때문이다.
- 오류는 MCP 도구 오류(`isError: true`)로 사람이 읽을 메시지를 준다. 기존 `ApiException` 메시지를 그대로 쓴다.
- 감사: MCP 요청도 `api_request_log` 에 남는다. 도구 이름을 함께 남긴다 **[빌더: 기존 컬럼에 맞춰]**. QA·댓글에 "MCP 로 작성됨" 표시는 하지 않는다 **[제안]**.

## 6. 프론트 설계

### 6.1 설정 > MCP (`/settings/mcp`)

`layouts/settings.vue` 의 **사용자** 그룹에 "MCP 연결" 항목 추가(모든 멤버에게 보임). 페이지 구성은 기존 설정 페이지(`github.vue`, `notifications.vue`)의 카드·버튼 스타일을 따른다.

```
MCP 연결
AI 도구(Claude 등)를 내 계정으로 QA Manager 에 연결합니다.

┌ 서버 주소 ─────────────────────────────────────────┐
│ https://qa.example.com/api/mcp              [복사] │
│ 할 수 있는 일: QA 조회·등록, 댓글 조회·등록, 멘션  │
└────────────────────────────────────────────────────┘

┌ 연결 방법 ─────────────────────────────────────────┐
│ [Claude (웹·데스크톱)] [Claude Code] [그 외]       │
│ 1. 설정 > 커넥터 > 커스텀 커넥터 추가              │
│ 2. 위 주소를 붙여넣기                              │
│ 3. 열리는 QA Manager 화면에서 "허용"               │
│ (Claude Code 탭: claude mcp add … 명령어   [복사]) │
└────────────────────────────────────────────────────┘

┌ 연결된 앱 ─────────────────────────────────────────┐
│ Claude          읽기·쓰기   연결 12-07  사용 방금  [연결 해제] │
│ Claude Code     읽기·쓰기   연결 12-01  사용 3일 전 [연결 해제] │
│ (없으면: 아직 연결된 앱이 없습니다.)               │
└────────────────────────────────────────────────────┘
```

- "연결 해제"는 확인 모달 후 `DELETE /api/mcp/connections/{id}`.
- `MCP_ENABLED=false` 면 주소·연결 방법 대신 "관리자가 MCP 를 비활성화했습니다" 안내만 보인다.
- 서버 주소가 `localhost` 이거나 `http://` 이면 "claude.ai 웹에서는 공개 HTTPS 주소가 필요합니다" 안내를 보인다.
- 구성: `pages/settings/mcp.vue` + `components/feature/settings/McpSettings.vue` + `composables/useMcp.ts` + `types/` 에 DTO. ko/en 문구 추가.
- 데모 빌드: `app/demo/api.ts` 에 mock 추가 — 예시 연결 2건, 해제 동작, 주소는 예시 값.

### 6.2 동의 화면 (`/oauth/consent?request=…`)

`blank` 레이아웃(로그인 화면과 같은 카드).

```
┌──────────────────────────────────────┐
│  QA Manager                          │
│  "Claude" 이(가) 내 계정에 연결하려고 합니다 │
│                                      │
│  홍길동 (hong) 계정으로               │
│   ✓ 프로젝트·QA·댓글 조회             │
│   ✓ QA 등록, 댓글 작성, 멘션          │
│                                      │
│  승인 후 이동: claude.ai              │
│  이 앱의 이름은 앱이 스스로 밝힌 것입니다. │
│  직접 연결을 시작한 경우에만 허용하세요.  │
│                                      │
│        [거부]        [허용]           │
└──────────────────────────────────────┘
```

- 요청이 만료·무효면 "연결 요청이 만료되었습니다. AI 도구에서 다시 시도하세요."
- 허용/거부 후 백엔드가 준 주소로 `window.location` 이동.

## 7. 배포·문서

- `docs/nginx.example.conf`: `location /.well-known/oauth-` → 백엔드 규칙 추가. `/api/mcp` 는 SSE 응답이 가능하므로 `proxy_buffering off`.
- 새 문서 `docs/MCP_INTEGRATION.md`(연결 방법, 도구 목록, 운영 조건: 공개 HTTPS). `docs/README.md`·루트 README 기능 목록·`docs/API.md`·`docs/DEPLOYMENT.md`(환경변수)·`docs/ARCHITECTURE.md`(스키마 V24) 갱신.
- CORS: `/api/oauth/register`, `/api/oauth/token`, `/.well-known/oauth-*`, `/api/mcp` 는 브라우저 기반 MCP 클라이언트를 위해 모든 Origin 을 허용하되 자격증명(쿠키)은 허용하지 않는다. 나머지 API 의 CORS 는 그대로.

- **보안 점검 단계 [제안]**: 구현 완료 후 병합 전에 OAuth·MCP 엔드포인트만 대상으로 별도 보안 리뷰를 한다(리다이렉트 검증, PKCE, 토큰 저장·회전, 속도 제한, CORS, 로그에 토큰 미노출). 공개 전환 전 체크리스트를 `docs/MCP_INTEGRATION.md` 에 둔다: HTTPS, `APP_PUBLIC_BASE_URL` 일치, nginx `.well-known` 규칙, `SECURITY_TRUSTED_PROXIES`, `MCP_ENABLED=true`.

## 8. 테스트

- 백엔드 단위·통합(기존 테스트 스타일): PKCE 검증, redirect_uri 완전 일치·loopback 포트 예외, 코드 1회용·만료, 리프레시 회전·재사용 감지, 폐기 조건 5가지(5.4), 범위 검사, 등록 속도 제한, 도구별 정상·오류, 멘션 본문 보정, `MCP_ENABLED=false`.
- 프론트: `npm run typecheck`, 설정 페이지·동의 화면 수동 확인(ko/en, 다크모드, 데모 빌드).
- 실제 연결 확인: 로컬에서 Claude Code 로 `http://localhost:8080/api/mcp` 연결 → 동의 → 도구 9개 호출. claude.ai 웹 커넥터 확인은 공개 HTTPS 환경이 있어야 하므로 로컬 완료 조건에서 제외하고 배포 후 확인 항목으로 남긴다.

## 9. 빌더에게 남기는 것

- 4장의 두 가지 확인(Spring Authorization Server 적합성, MCP 라이브러리 선택).
- MCP 세션 방식(무상태 권장 — 블루/그린 두 인스턴스가 번갈아 받아도 동작해야 함).
- 속도 제한·정리 작업의 구체 구현, 감사 로그에 도구 이름을 남기는 방식.
- `search_qa` 필터의 정확한 범위(기존 쿼리 기준).
- 화면 세부 문구·아이콘·간격(기존 설정 페이지 따름).
