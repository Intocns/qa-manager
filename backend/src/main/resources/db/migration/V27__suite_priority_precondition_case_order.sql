-- 스위트(시나리오) 중요도 · 사전조건, 스위트 안 케이스 순서
-- - test_suite.priority     : P0 / P1 / P2 (TC 중요도와 같은 어휘). 미지정 NULL
-- - test_suite.precondition : 시나리오 공통 사전조건 — 소속 TC 모두에 앞서 적용
-- - test_case.sort_order    : 스위트 안 순서. 기존 케이스는 id 순서를 그대로 유지한다

ALTER TABLE test_suite
    ADD COLUMN priority     VARCHAR(20) NULL AFTER requirement_id,
    ADD COLUMN precondition TEXT        NULL AFTER priority;

ALTER TABLE test_case
    ADD COLUMN sort_order INT NOT NULL DEFAULT 0 AFTER suite_id;

UPDATE test_case SET sort_order = id;
