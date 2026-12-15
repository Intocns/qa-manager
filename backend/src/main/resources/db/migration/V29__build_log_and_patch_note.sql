-- 빌드 로그: 백엔드가 새 커밋으로 처음 뜰 때 한 줄 남긴다. id 가 곧 빌드 번호.
CREATE TABLE build_log (
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    commit_sha  VARCHAR(40) NOT NULL,
    deployed_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_build_log_commit (commit_sha)
);

-- 패치노트: 관리자가 작성, 모든 사용자가 읽는다. build_number 는 작성 당시 빌드(선택).
CREATE TABLE patch_note (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    title        VARCHAR(200) NOT NULL,
    content      TEXT         NULL,
    build_number BIGINT       NULL,
    created_at   DATETIME(6)  NOT NULL,
    updated_at   DATETIME(6)  NOT NULL,
    PRIMARY KEY (id)
);
