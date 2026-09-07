-- 임시 비밀번호 상태와 비밀번호 변경 시각.
-- - password_reset_required: 관리자 초기화·초기 관리자 생성으로 걸린 임시 비밀번호 상태. true 면 비밀번호 변경 외 API 차단.
-- - password_changed_at: 이 시각 이전에 발급된 JWT(access/refresh)는 무효 — 비밀번호를 바꾸면 다른 기기·탈취 세션이 끊긴다.
--   기존 행은 NULL → 기존 토큰은 그대로 유효.
ALTER TABLE team_member
    ADD COLUMN password_reset_required TINYINT(1)  NOT NULL DEFAULT 0 AFTER password_hash,
    ADD COLUMN password_changed_at     DATETIME(6) NULL AFTER password_reset_required;
