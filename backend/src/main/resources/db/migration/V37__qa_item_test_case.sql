-- QA 가 나온 테스트 케이스. 런에서 FAIL 로 만든 QA 만 채우고, 그냥 등록한 QA 는 NULL.
-- 같은 TC 에서 나온 QA 를 묶어 보는 데 쓴다. TC 가 지워지면 링크만 끊긴다.
ALTER TABLE qa_item
    ADD COLUMN test_case_id BIGINT NULL,
    ADD CONSTRAINT fk_qa_item_test_case FOREIGN KEY (test_case_id) REFERENCES test_case (id) ON DELETE SET NULL,
    ADD KEY idx_qa_item_test_case (test_case_id);

-- 기존 데이터: 런 실행 항목이 가리키던 QA 에 그 항목의 원본 TC 를 채운다.
UPDATE qa_item q
    JOIN test_run_case rc ON rc.qa_item_id = q.id
SET q.test_case_id = rc.case_id
WHERE rc.case_id IS NOT NULL;
