-- 업데이트 상단 고정 — 프로젝트 고정(project_pin)처럼 사람마다 따로 둔다. 공유되는 정렬 순서(sort_order)는 바뀌지 않는다.

CREATE TABLE project_update_pin (
    update_id       BIGINT      NOT NULL,
    member_id       BIGINT      NOT NULL,
    created_at      DATETIME(6) NOT NULL,
    PRIMARY KEY (update_id, member_id),
    CONSTRAINT fk_update_pin_update FOREIGN KEY (update_id) REFERENCES project_update(id) ON DELETE CASCADE,
    CONSTRAINT fk_update_pin_member FOREIGN KEY (member_id) REFERENCES team_member(id) ON DELETE CASCADE,
    KEY ix_update_pin_member (member_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
