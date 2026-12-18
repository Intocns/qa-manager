-- 테스트 런 시나리오 흐름의 분기.
-- 분기가 없는 런은 flow_json 이 null 이고, 시나리오 순서는 지금처럼 sort_order 만 쓴다.
ALTER TABLE test_run
    ADD COLUMN flow_json LONGTEXT NULL;            -- 흐름 그림 {nodes, edges} (프론트가 구조를 정한다)

ALTER TABLE test_run_suite
    ADD COLUMN flow_node    VARCHAR(40)  NULL,                  -- 흐름의 어느 카드인지
    ADD COLUMN branch_key   VARCHAR(255) NOT NULL DEFAULT '',   -- 케이스별로 나뉜 항목의 갈래 조합. 한 번만 하면 빈 문자열
    ADD COLUMN branch_label VARCHAR(255) NULL;                  -- 화면에 붙이는 케이스 이름
