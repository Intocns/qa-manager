-- 런을 복제할 때 이전 회차 이후 원본 TC 가 수정된 항목. 최신 TC 내용으로 바꾸고 결과는 대기로 되돌렸다는 표시 겸 TC 수정 시각.
ALTER TABLE test_run_case
    ADD COLUMN case_updated_at DATETIME NULL AFTER case_id;
