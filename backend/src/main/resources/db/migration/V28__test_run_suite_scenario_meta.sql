-- 런 시나리오 스냅샷에 시나리오 중요도 · 사전조건 · 예상결과 추가 (런 화면에서 수행자가 본다)
-- 기존 런은 스냅샷이 없었으므로 지금 원본 스위트 값으로 채운다 (원본이 지워진 시나리오는 비움)

ALTER TABLE test_run_suite
    ADD COLUMN priority        VARCHAR(20) NULL AFTER category,
    ADD COLUMN precondition    TEXT        NULL AFTER priority,
    ADD COLUMN expected_result TEXT        NULL AFTER precondition;

UPDATE test_run_suite rs
    JOIN test_suite s ON s.id = rs.suite_id
SET rs.priority        = s.priority,
    rs.precondition    = s.precondition,
    rs.expected_result = s.expected_result;
