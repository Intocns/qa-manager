#!/usr/bin/env bash
# ─────────────────────────────────────────────────────────────
# QA Manager 무중단 배포 (blue / green)
#
# backend·frontend 를 파랑(기본 서비스)과 초록(profile: green) 두 벌로 두고,
# 지금 켜져 있는 색의 반대 색을 새 이미지로 띄운 뒤 정상(healthy)이 되면 이전 색을 내린다.
# nginx upstream 에 두 색이 있어(초록은 backup) 한 색을 내리는 순간 다른 색이 받으므로 끊김이 없다.
#
# 사용:   git pull && ./deploy.sh
# 전제:   docs/nginx.example.conf 처럼 upstream 에 파랑/초록 포트가 모두 있고 초록은 `backup` 일 것
#         (백엔드 8357/8358, 프론트 3247/3248). backup 이 없으면 두 색이 겹치는 동안 요청이 번갈아
#         가서 새 HTML + 옛 JS 청크 조합으로 화면이 깨진다.
# 환경:   ENV_FILE (기본 .env) / HEALTH_TIMEOUT (기본 180초)
#
# 명시적 nginx 전환 (권장, 선택):
#   NGINX_UPSTREAM_FILE 을 지정하면 새 색이 healthy 가 된 "뒤에" 그 파일의 upstream 을 새 색 기본으로 다시 쓰고
#   nginx 를 reload 한 다음 옛 색을 내린다. 지정하지 않으면 예전처럼 nginx 의 고정 설정(파랑 기본 + 초록 backup)에 맡긴다.
#   고정 설정은 초록 → 파랑 배포 때 파랑 컨테이너가 뜨는 순간부터(앱이 준비되기 전) nginx 가 파랑으로 보내므로,
#   재시도되지 않는 POST(MCP 호출·토큰 발급 포함)가 그 사이 502 로 실패할 수 있다.
#     NGINX_UPSTREAM_FILE  nginx 가 include 하는 upstream 파일 경로 (배포 계정이 쓸 수 있어야 한다)
#     NGINX_RELOAD_CMD     설정 검사 + reload 명령 (기본: sudo nginx -t && sudo nginx -s reload)
#   처음 한 번:  NGINX_UPSTREAM_FILE=/etc/nginx/qa-manager/upstream.conf ./deploy.sh write-upstream
#   (현재 활성 색 기준으로 파일만 쓰고 reload 한다. docs/nginx.example.conf 의 include 안내 참고)
# 주의:   새 백엔드가 뜨면서 Flyway 마이그레이션이 먼저 적용되고 잠시 옛 백엔드도 같은 DB 를 쓴다.
#         컬럼 삭제·이름 변경처럼 옛 코드가 깨지는 스키마 변경은 두 단계로 나눠 배포할 것.
# ─────────────────────────────────────────────────────────────
set -euo pipefail
cd "$(dirname "$0")"

ENV_FILE=${ENV_FILE:-.env}
HEALTH_TIMEOUT=${HEALTH_TIMEOUT:-180}
STATE_FILE=.deploy-active
NGINX_UPSTREAM_FILE=${NGINX_UPSTREAM_FILE:-}
NGINX_RELOAD_CMD=${NGINX_RELOAD_CMD:-sudo nginx -t && sudo nginx -s reload}

compose() { docker compose --env-file "$ENV_FILE" --profile green "$@"; }
services_of() { if [ "$1" = blue ]; then echo "backend frontend"; else echo "backend-green frontend-green"; fi; }
containers_of() { if [ "$1" = blue ]; then echo "qa-manager-backend qa-manager-frontend"; else echo "qa-manager-backend-green qa-manager-frontend-green"; fi; }
running() { docker ps --format '{{.Names}}' | grep -qx "$1"; }

# 주어진 색을 기본, 반대 색을 backup 으로 하는 upstream 설정을 출력한다.
upstream_conf() {
  local be_main be_backup fe_main fe_backup
  if [ "$1" = blue ]; then be_main=8357; be_backup=8358; fe_main=3247; fe_backup=3248
  else be_main=8358; be_backup=8357; fe_main=3248; fe_backup=3247; fi
  cat <<CONF
# deploy.sh 가 관리하는 파일 — 직접 고치지 말 것. 활성 색: $1
upstream qa_backend {
    server 127.0.0.1:${be_main} max_fails=1 fail_timeout=5s;
    server 127.0.0.1:${be_backup} max_fails=1 fail_timeout=5s backup;
    keepalive 32;
}
upstream qa_frontend {
    server 127.0.0.1:${fe_main} max_fails=1 fail_timeout=5s;
    server 127.0.0.1:${fe_backup} max_fails=1 fail_timeout=5s backup;
    keepalive 32;
}
CONF
}

# nginx 를 주어진 색으로 전환한다. 설정 검사·reload 가 실패하면 파일을 되돌리고 1 을 돌려준다.
switch_nginx() {
  local color=$1 tmp backup=""
  tmp=$(mktemp "${NGINX_UPSTREAM_FILE}.XXXXXX")
  upstream_conf "$color" > "$tmp"
  chmod 644 "$tmp"
  if [ -f "$NGINX_UPSTREAM_FILE" ]; then
    backup="${NGINX_UPSTREAM_FILE}.prev"
    cp -p "$NGINX_UPSTREAM_FILE" "$backup"
  fi
  mv "$tmp" "$NGINX_UPSTREAM_FILE"
  if sh -c "$NGINX_RELOAD_CMD"; then
    return 0
  fi
  echo "✖ nginx 설정 검사/reload 실패 — upstream 파일을 되돌립니다" >&2
  if [ -n "$backup" ]; then
    mv "$backup" "$NGINX_UPSTREAM_FILE"
    sh -c "$NGINX_RELOAD_CMD" >/dev/null 2>&1 || true
  else
    rm -f "$NGINX_UPSTREAM_FILE"
  fi
  return 1
}

# 현재 색: 상태 파일 → 없으면 떠 있는 컨테이너로 판단 → 둘 다 없으면 첫 배포
active=$(cat "$STATE_FILE" 2>/dev/null || true)
if [ -z "$active" ]; then
  if running qa-manager-backend-green; then active=green
  elif running qa-manager-backend; then active=blue
  else active=none; fi
fi
case "$active" in
  green) next=blue ;;
  blue)  next=green ;;
  *)     next=blue ;;
esac

# ./deploy.sh write-upstream — 배포 없이 현재 활성 색 기준으로 upstream 파일만 쓰고 reload (처음 설정할 때)
if [ "${1:-}" = write-upstream ]; then
  if [ -z "$NGINX_UPSTREAM_FILE" ]; then echo "✖ NGINX_UPSTREAM_FILE 을 지정하세요" >&2; exit 1; fi
  color=$active; [ "$color" = none ] && color=blue
  switch_nginx "$color"
  echo "✅ $NGINX_UPSTREAM_FILE 작성 — $color 기본"
  exit 0
fi

echo "▶ 현재 활성: $active → 새로 띄울 색: $next"
if [ -z "$NGINX_UPSTREAM_FILE" ]; then
  echo "  (NGINX_UPSTREAM_FILE 미지정 — nginx 고정 설정(파랑 기본 + 초록 backup)에 맡깁니다. 파일 위쪽 설명 참고)"
fi

echo "▶ 이미지 빌드 (backend, frontend) — 두 색이 같은 이미지 태그를 쓴다"
compose build backend frontend

# 빌드 번호용 커밋 — 새 백엔드가 이 커밋으로 처음 뜰 때 build_log 에 기록한다 (사이드바 빌드 버전)
export BUILD_COMMIT=$(git rev-parse --short HEAD 2>/dev/null || true)

echo "▶ $next 기동 (커밋 ${BUILD_COMMIT:-없음})"
# shellcheck disable=SC2046
compose up -d --no-deps --no-build $(services_of "$next")

echo "▶ 정상(healthy) 대기 — 최대 ${HEALTH_TIMEOUT}초"
deadline=$((SECONDS + HEALTH_TIMEOUT))
for c in $(containers_of "$next"); do
  until [ "$(docker inspect --format '{{.State.Health.Status}}' "$c" 2>/dev/null || echo missing)" = healthy ]; do
    if [ "$SECONDS" -ge "$deadline" ]; then
      echo "✖ $c 가 시간 안에 healthy 가 되지 않았습니다. 최근 로그:" >&2
      docker logs --tail 60 "$c" >&2 || true
      if [ "$active" != none ]; then
        echo "▶ 롤백: $next 를 내리고 $active 를 그대로 둡니다" >&2
        # shellcheck disable=SC2046
        compose stop $(services_of "$next") >/dev/null 2>&1 || true
      fi
      exit 1
    fi
    sleep 3
  done
  echo "  ✔ $c healthy"
done

if [ -n "$NGINX_UPSTREAM_FILE" ]; then
  echo "▶ nginx 를 $next 로 전환"
  if ! switch_nginx "$next"; then
    if [ "$active" != none ] && [ "$active" != "$next" ]; then
      echo "▶ 롤백: $next 를 내리고 $active 를 그대로 둡니다" >&2
      # shellcheck disable=SC2046
      compose stop $(services_of "$next") >/dev/null 2>&1 || true
    fi
    exit 1
  fi
fi

if [ "$active" != none ] && [ "$active" != "$next" ]; then
  echo "▶ 이전 색($active) 정리 — 처리 중인 요청은 마치고 내려간다 (graceful)"
  # shellcheck disable=SC2046
  compose stop $(services_of "$active")
fi
echo "$next" > "$STATE_FILE"
echo "✅ 배포 완료 — $next 활성"
