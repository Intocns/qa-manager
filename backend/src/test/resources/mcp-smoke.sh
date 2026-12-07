#!/usr/bin/env bash
# MCP 수동 확인(스모크) 스크립트.
#   등록 → 쿠키 로그인 → authorize → decision → token(PKCE) → POST /api/mcp tools/list → 토큰 폐기(연결 폐기)
#
# 사용:
#   QAM_USER=<아이디> QAM_PASS=<비밀번호> [QAM_BASE=http://localhost:8090] backend/src/test/resources/mcp-smoke.sh
#
# 등록 도구까지 확인하려면 QAM_WRITE_SMOKE=1 을 준다(QAM_UPDATE_ID·QAM_MENTION_ID 로 대상을 고정할 수도 있다.
# 없으면 첫 프로젝트의 첫 업데이트, 로그인 사용자가 아닌 첫 멤버를 쓴다).
#   → create_qa("[MCP smoke]" 제목) → add_comment(멘션) 호출 후, 웹과 같은 REST API 로 테스터·작성자를 확인한다.
#   (테스트 데이터는 지우지 않고 남는다. 멘션 알림은 대상 멤버로 로그인해야 API 로 보이므로 여기서는 확인하지 않는다.)
#
# - 아이디·비밀번호·토큰·인가 코드·code_verifier 는 출력하지 않는다. 출력은 도구 이름 목록뿐이다.
# - 비밀 값은 명령줄 인자로 넘기지 않는다(파일·표준입력으로만).
# - 등록한 클라이언트 행은 지울 API 가 없어 남는다. 연결은 마지막에 /api/oauth/revoke 로 폐기한다.
# 필요: bash, curl, openssl, python3. 서버는 MCP_ENABLED=true, 로그인 OTP 가 필요 없는 상태여야 한다.
set -euo pipefail
set +x

: "${QAM_USER:?QAM_USER 가 필요합니다}"
: "${QAM_PASS:?QAM_PASS 가 필요합니다}"
BASE="${QAM_BASE:-http://localhost:8090}"
REDIRECT_URI="http://localhost:9999/callback"

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
JAR="$WORK/cookies"

json_get() { # json_get <key> < json  — 최상위 키 값
  python3 -I -c 'import json,sys; v=json.load(sys.stdin).get(sys.argv[1]); print("" if v is None else v)' "$1"
}

fail() { echo "실패: $1" >&2; exit 1; }

# 1) 동적 클라이언트 등록
CLIENT_ID="$(curl -sS -f -X POST "$BASE/api/oauth/register" -H 'Content-Type: application/json' \
  --data-binary "{\"client_name\":\"mcp-smoke\",\"redirect_uris\":[\"$REDIRECT_URI\"],\"token_endpoint_auth_method\":\"none\"}" \
  | json_get client_id)" || fail "클라이언트 등록"
[ -n "$CLIENT_ID" ] || fail "클라이언트 등록(client_id 없음)"

# 2) 쿠키 로그인 (자격 증명은 표준입력으로)
python3 -I -c 'import json,os; print(json.dumps({"username": os.environ["QAM_USER"], "password": os.environ["QAM_PASS"]}))' \
  | curl -sS -f -c "$JAR" -X POST "$BASE/api/auth/login" -H 'Content-Type: application/json' --data-binary @- \
  > "$WORK/login.json" || fail "로그인"
[ "$(json_get otpRequired < "$WORK/login.json")" != "True" ] || fail "로그인에 OTP 가 필요합니다"

# 3) PKCE (S256)
VERIFIER="$(openssl rand -base64 48 | tr '+/' '-_' | tr -d '=\n')"
CHALLENGE="$(printf '%s' "$VERIFIER" | openssl dgst -sha256 -binary | openssl base64 -A | tr '+/' '-_' | tr -d '=')"
STATE="$(openssl rand -hex 8)"

# 4) authorize → 동의 화면 주소(request=<id>)로 302
CONSENT_URL="$(curl -sS -o /dev/null -w '%{redirect_url}' -G "$BASE/api/oauth/authorize" \
  --data-urlencode response_type=code --data-urlencode "client_id=$CLIENT_ID" \
  --data-urlencode "redirect_uri=$REDIRECT_URI" --data-urlencode "code_challenge=$CHALLENGE" \
  --data-urlencode code_challenge_method=S256 --data-urlencode "state=$STATE" \
  --data-urlencode 'scope=qa:read qa:write')"
REQUEST_ID="$(python3 -I -c 'import sys,urllib.parse as u; print(u.parse_qs(u.urlparse(sys.argv[1]).query).get("request",[""])[0])' "$CONSENT_URL")"
[ -n "$REQUEST_ID" ] || fail "authorize(동의 화면으로 이동하지 않음)"

# 5) 동의(decision) — 브라우저 대신 쿠키로 직접 호출
curl -sS -f -b "$JAR" -X POST "$BASE/api/oauth/authorize/decision" -H 'Content-Type: application/json' \
  --data-binary "{\"requestId\":\"$REQUEST_ID\",\"approve\":true}" > "$WORK/decision.json" || fail "동의"
python3 -I - "$STATE" "$WORK/decision.json" "$WORK/code" <<'PY' || fail "동의 응답(code/state)"
import json, sys, urllib.parse as u
state, decision, out = sys.argv[1], sys.argv[2], sys.argv[3]
q = u.parse_qs(u.urlparse(json.load(open(decision))["redirectUrl"]).query)
if q.get("state", [""])[0] != state or not q.get("code"):
    sys.exit(1)
open(out, "w").write(q["code"][0])
PY

# 6) 토큰 교환 (값은 파일로 넘긴다)
python3 -I - "$CLIENT_ID" "$REDIRECT_URI" "$WORK/code" "$WORK/token-form" <<PY
import sys, urllib.parse as u
client_id, redirect_uri, code_file, out = sys.argv[1:5]
open(out, "w").write(u.urlencode({"grant_type": "authorization_code", "client_id": client_id,
    "code": open(code_file).read(), "redirect_uri": redirect_uri, "code_verifier": "$VERIFIER"}))
PY
curl -sS -f -X POST "$BASE/api/oauth/token" -H 'Content-Type: application/x-www-form-urlencoded' \
  --data-binary @"$WORK/token-form" > "$WORK/token.json" || fail "토큰 교환"
printf 'Authorization: Bearer %s\n' "$(json_get access_token < "$WORK/token.json")" > "$WORK/auth-header"
printf 'token=%s' "$(json_get refresh_token < "$WORK/token.json")" > "$WORK/revoke-form"

# 7) tools/list — 도구 이름만 출력
curl -sS -f -X POST "$BASE/api/mcp" -H @"$WORK/auth-header" -H 'Content-Type: application/json' \
  -H 'Accept: application/json, text/event-stream' \
  --data-binary '{"jsonrpc":"2.0","id":1,"method":"tools/list"}' > "$WORK/tools.json" || fail "tools/list"
python3 -I -c 'import json,sys; [print(n) for n in sorted(t["name"] for t in json.load(sys.stdin)["result"]["tools"])]' \
  < "$WORK/tools.json"

# 7-2) 등록 도구(선택) — 값(id·상태 코드)만 출력한다
if [ "${QAM_WRITE_SMOKE:-}" = "1" ]; then
  call_tool() { # call_tool <이름> <인자 JSON> — 결과 text content 의 JSON 을 $WORK/tool-result.json 에 쓴다
    python3 -I -c 'import json,sys; print(json.dumps({"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":sys.argv[1],"arguments":json.loads(sys.argv[2])}}))' "$1" "$2" > "$WORK/call.json"
    curl -sS -f -X POST "$BASE/api/mcp" -H @"$WORK/auth-header" -H 'Content-Type: application/json' \
      -H 'Accept: application/json, text/event-stream' --data-binary @"$WORK/call.json" > "$WORK/call-out.json" || fail "$1 호출"
    python3 -I - "$WORK/call-out.json" "$WORK/tool-result.json" <<'PY' || fail "$1 결과(isError)"
import json, sys
r = json.load(open(sys.argv[1]))["result"]
text = r["content"][0]["text"]
if r.get("isError"):
    print("isError:", text[:200], file=sys.stderr); sys.exit(1)
open(sys.argv[2], "w").write(text)
PY
  }
  first_id() { # first_id <식별 python 조건> — $WORK/tool-result.json(배열)에서 조건을 만족하는 첫 id
    python3 -I -c 'import json,os,sys; print(next((str(x["id"]) for x in json.load(open(sys.argv[1])) if eval(sys.argv[2], {"x": x, "me": os.environ["QAM_USER"]})), ""))' "$WORK/tool-result.json" "$1"
  }
  if [ -z "${QAM_UPDATE_ID:-}" ]; then
    call_tool list_projects '{}'; PROJECT_ID="$(first_id 'True')"
    call_tool list_updates "{\"projectId\": $PROJECT_ID}"; QAM_UPDATE_ID="$(first_id 'True')"
  fi
  if [ -z "${QAM_MENTION_ID:-}" ]; then
    call_tool list_members '{}'; QAM_MENTION_ID="$(first_id 'x["username"] != me')"
  fi
  [ -n "$QAM_UPDATE_ID" ] && [ -n "$QAM_MENTION_ID" ] || fail "대상 업데이트/멤버를 찾지 못함"
  echo "대상: updateId=$QAM_UPDATE_ID mentionId=$QAM_MENTION_ID"
  call_tool create_qa "{\"updateId\": $QAM_UPDATE_ID, \"title\": \"[MCP smoke] create_qa\", \"description\": \"MCP 스모크 확인용\", \"priority\": \"low\"}"
  QA_ID="$(json_get id < "$WORK/tool-result.json")"
  echo "create_qa: qaId=$QA_ID status=$(json_get status < "$WORK/tool-result.json")"
  call_tool add_comment "{\"qaId\": $QA_ID, \"content\": \"[MCP smoke] 확인 부탁\", \"mentionMemberIds\": [$QAM_MENTION_ID]}"
  echo "add_comment: commentId=$(json_get id < "$WORK/tool-result.json")"
  # 웹과 같은 REST API(쿠키)로 확인
  curl -sS -f -b "$JAR" "$BASE/api/qa/$QA_ID" > "$WORK/qa.json" || fail "QA 조회"
  curl -sS -f -b "$JAR" "$BASE/api/qa/$QA_ID/comments" > "$WORK/comments.json" || fail "댓글 조회"
  python3 -I - "$WORK/qa.json" "$WORK/comments.json" <<'PY'
import json, sys
qa = json.load(open(sys.argv[1])); cs = json.load(open(sys.argv[2]))
print("QA:", {"id": qa.get("id"), "testerId": (qa.get("tester") or {}).get("id"), "status": qa.get("status"), "priority": qa.get("priority")})
print("comments:", [{"id": c.get("id"), "authorId": (c.get("author") or {}).get("id"), "content": c.get("content")} for c in cs])
PY
  curl -sS -f -b "$JAR" -G "$BASE/api/search" --data-urlencode 'q=[MCP smoke]' --data-urlencode 'types=qa' > "$WORK/search.json" || fail "통합 검색"
  python3 -I -c 'import json,sys; d=json.load(open(sys.argv[1])); print("search keys:", sorted(d.keys())); print("search hit qaId in results:", sys.argv[2] in json.dumps(d))' "$WORK/search.json" "$QA_ID"
fi

# 8) 정리 — 리프레시 토큰 폐기(연결 폐기)
curl -sS -f -o /dev/null -X POST "$BASE/api/oauth/revoke" -H 'Content-Type: application/x-www-form-urlencoded' \
  --data-binary @"$WORK/revoke-form" || fail "폐기"
echo "연결 폐기 완료" >&2
