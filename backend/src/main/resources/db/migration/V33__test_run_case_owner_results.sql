-- 실행 항목의 결과를 담당자(정)와 담당자(부)가 따로 남긴다.
-- result 는 두 칸을 합친 OS 결과(저장할 때 다시 계산), note·executed_at·executed_by 는 담당자(정) 칸이다.
ALTER TABLE test_run_case
    ADD COLUMN main_result     VARCHAR(20) NOT NULL DEFAULT 'PENDING' AFTER result,
    ADD COLUMN sub_result      VARCHAR(20) NOT NULL DEFAULT 'PENDING' AFTER main_result,
    ADD COLUMN sub_note        TEXT        NULL AFTER note,
    ADD COLUMN sub_executed_at DATETIME    NULL AFTER executed_by,
    ADD COLUMN sub_executed_by BIGINT      NULL AFTER sub_executed_at,
    ADD CONSTRAINT fk_test_run_case_sub_executed_by FOREIGN KEY (sub_executed_by) REFERENCES team_member (id) ON DELETE SET NULL;

-- 기존 결과는 누가 적었든 담당자(정) 칸으로 옮긴다 — result 가 그대로라 런 집계가 바뀌지 않는다.
UPDATE test_run_case SET main_result = result;
