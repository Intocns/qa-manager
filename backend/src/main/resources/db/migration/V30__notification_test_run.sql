-- 테스트 담당자·확인자 지정 알림 — 누르면 해당 테스트 런으로 이동한다. 런이 지워지면 링크만 끊긴다.

ALTER TABLE notification
    ADD COLUMN test_run_id BIGINT NULL AFTER qa_item_id,
    ADD CONSTRAINT fk_nt_test_run FOREIGN KEY (test_run_id) REFERENCES test_run (id) ON DELETE SET NULL;
