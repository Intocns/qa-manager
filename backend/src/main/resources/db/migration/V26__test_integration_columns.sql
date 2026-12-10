-- 통합테스트(노션 시나리오 · TC 양식) 반영
-- - test_suite     : 시나리오 고정 정보 (시나리오 ID · 대분류 · 중분류 · 화면/요구사항 ID · 예상결과 · 기본 OS)
-- - test_case      : TC 고정 정보 (TC ID · 중/소분류 · 화면/요구사항 ID · 테스트 데이터)
-- - test_run_suite : 회차(런)별 시나리오 수행 정보 (담당자 정/부 · 확인자 · 상태 · 결과 · 날짜). 시나리오 스냅샷 포함
-- - test_run_case  : TC 스냅샷 컬럼 + 테스터(executed_by) + 소속 런 시나리오(run_suite_id)
-- - 테스트 케이스 중요도: QA 와 같던 low/medium/high/critical → P0/P1/P2 (critical·high → P0, medium → P1, low → P2)
-- - 수행 결과(result)에 NT · NA 추가는 문자열 컬럼이라 스키마 변경 없음

ALTER TABLE test_suite
    ADD COLUMN code            VARCHAR(50)  NULL AFTER name,
    ADD COLUMN category        VARCHAR(100) NULL AFTER code,
    ADD COLUMN category_mid    VARCHAR(100) NULL AFTER category,
    ADD COLUMN screen_id       VARCHAR(100) NULL AFTER category_mid,
    ADD COLUMN requirement_id  VARCHAR(100) NULL AFTER screen_id,
    ADD COLUMN expected_result TEXT         NULL AFTER requirement_id,
    ADD COLUMN platforms       VARCHAR(50)  NULL AFTER expected_result; -- 쉼표 구분 (예: ANDROID,IOS)

ALTER TABLE test_case
    ADD COLUMN code           VARCHAR(50)  NULL AFTER suite_id,
    ADD COLUMN category_mid   VARCHAR(100) NULL AFTER title,
    ADD COLUMN category_sub   VARCHAR(100) NULL AFTER category_mid,
    ADD COLUMN screen_id      VARCHAR(100) NULL AFTER category_sub,
    ADD COLUMN requirement_id VARCHAR(100) NULL AFTER screen_id,
    ADD COLUMN test_data      TEXT         NULL AFTER precondition,
    ALTER COLUMN priority SET DEFAULT 'P1';

UPDATE test_case SET priority = CASE priority
    WHEN 'critical' THEN 'P0' WHEN 'high' THEN 'P0' WHEN 'low' THEN 'P2' ELSE 'P1' END;

CREATE TABLE test_run_suite (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    run_id          BIGINT       NOT NULL,
    suite_id        BIGINT       NULL,               -- 원본 시나리오 (삭제돼도 스냅샷은 남는다)
    sort_order      INT          NOT NULL DEFAULT 0,
    code            VARCHAR(50)  NULL,               -- 스냅샷
    name            VARCHAR(100) NOT NULL,           -- 스냅샷
    category        VARCHAR(100) NULL,               -- 스냅샷
    owner_main_id   BIGINT       NULL,               -- 담당자(정)
    owner_sub_id    BIGINT       NULL,               -- 담당자(부)
    reviewer_id     BIGINT       NULL,               -- 확인자
    status          VARCHAR(20)  NOT NULL DEFAULT 'NOT_STARTED', -- NOT_STARTED / IN_PROGRESS / RETEST / DONE
    result          VARCHAR(20)  NOT NULL DEFAULT 'PENDING',     -- PENDING / PASS / FAIL / BLOCKED / NT
    note            TEXT         NULL,               -- 비고(결함별 요약)
    started_at      DATE         NULL,               -- 테스트 수행일
    completed_at    DATE         NULL,               -- 테스트 완료일
    reviewed_at     DATE         NULL,               -- 확인일
    created_at      DATETIME     NOT NULL,
    updated_at      DATETIME     NOT NULL,
    CONSTRAINT fk_test_run_suite_run      FOREIGN KEY (run_id)        REFERENCES test_run (id)    ON DELETE CASCADE,
    CONSTRAINT fk_test_run_suite_suite    FOREIGN KEY (suite_id)      REFERENCES test_suite (id)  ON DELETE SET NULL,
    CONSTRAINT fk_test_run_suite_owner1   FOREIGN KEY (owner_main_id) REFERENCES team_member (id) ON DELETE SET NULL,
    CONSTRAINT fk_test_run_suite_owner2   FOREIGN KEY (owner_sub_id)  REFERENCES team_member (id) ON DELETE SET NULL,
    CONSTRAINT fk_test_run_suite_reviewer FOREIGN KEY (reviewer_id)   REFERENCES team_member (id) ON DELETE SET NULL,
    KEY idx_test_run_suite_run (run_id)
);

ALTER TABLE test_run_case
    ADD COLUMN run_suite_id   BIGINT       NULL AFTER run_id,
    ADD COLUMN code           VARCHAR(50)  NULL AFTER sort_order,
    ADD COLUMN category_mid   VARCHAR(100) NULL AFTER title,
    ADD COLUMN category_sub   VARCHAR(100) NULL AFTER category_mid,
    ADD COLUMN screen_id      VARCHAR(100) NULL AFTER category_sub,
    ADD COLUMN requirement_id VARCHAR(100) NULL AFTER screen_id,
    ADD COLUMN test_data      TEXT         NULL AFTER precondition,
    ADD COLUMN executed_by    BIGINT       NULL AFTER executed_at,
    ADD CONSTRAINT fk_test_run_case_run_suite FOREIGN KEY (run_suite_id) REFERENCES test_run_suite (id) ON DELETE SET NULL,
    ADD CONSTRAINT fk_test_run_case_executed_by FOREIGN KEY (executed_by) REFERENCES team_member (id) ON DELETE SET NULL;

UPDATE test_run_case SET priority = CASE priority
    WHEN 'critical' THEN 'P0' WHEN 'high' THEN 'P0' WHEN 'low' THEN 'P2' ELSE 'P1' END;
