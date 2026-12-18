-- 테스트 케이스 수정 이력. 수정 한 번에 한 줄.
-- changes_json: [{ field, before, after }] — 바뀐 항목만 (steps 는 스텝 배열, 나머지는 문자열)
-- resets_json : [{ runId, runName, platform, branchLabel, mainResult, subResult }] — 이 수정으로 결과를 초기화한 진행 중 런의 실행 항목.
--               런이 지워져도 읽히도록 런 이름을 복사해 둔다. 초기화한 항목이 없으면 NULL.
--               branchLabel 은 케이스별 분기로 나뉜 런에서 그 항목이 속한 분기 이름 (V34), 아니면 null.
-- (V35 는 런 복제 '수정됨' 표시 브랜치가 쓴다)
CREATE TABLE test_case_history (
    id           BIGINT AUTO_INCREMENT PRIMARY KEY,
    case_id      BIGINT   NOT NULL,
    member_id    BIGINT   NULL,
    changes_json LONGTEXT NOT NULL,
    resets_json  LONGTEXT NULL,
    created_at   DATETIME NOT NULL,
    CONSTRAINT fk_test_case_history_case FOREIGN KEY (case_id) REFERENCES test_case (id) ON DELETE CASCADE,
    KEY idx_test_case_history_case (case_id, id)
);
