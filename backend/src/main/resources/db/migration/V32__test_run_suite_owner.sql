-- 런 시나리오의 담당자(정)를 OS마다 따로 둔다.
-- platform: PC / ANDROID / IOS / COMMON(OS 구분 없는 항목). 줄이 없으면 미지정.
-- 부담당자(owner_sub_id)·확인자(reviewer_id)는 지금처럼 시나리오에 하나.

CREATE TABLE test_run_suite_owner (
    run_suite_id BIGINT      NOT NULL,
    platform     VARCHAR(20) NOT NULL,
    member_id    BIGINT      NOT NULL,
    PRIMARY KEY (run_suite_id, platform),
    CONSTRAINT fk_run_suite_owner_suite  FOREIGN KEY (run_suite_id) REFERENCES test_run_suite (id) ON DELETE CASCADE,
    CONSTRAINT fk_run_suite_owner_member FOREIGN KEY (member_id)    REFERENCES team_member (id)    ON DELETE CASCADE,
    KEY ix_run_suite_owner_member (member_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- 기존 담당자(정)는 그 시나리오에 실제로 있는 OS마다 옮긴다.
-- owner_main_id 는 되돌릴 때를 위해 남겨 두지만 더는 읽거나 쓰지 않는다.
INSERT INTO test_run_suite_owner (run_suite_id, platform, member_id)
SELECT DISTINCT s.id, COALESCE(c.platform, 'COMMON'), s.owner_main_id
FROM test_run_suite s
JOIN test_run_case c ON c.run_suite_id = s.id
WHERE s.owner_main_id IS NOT NULL;
