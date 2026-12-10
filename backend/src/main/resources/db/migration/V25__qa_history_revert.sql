-- 변경 이력 되돌리기
-- reverted_at : 되돌린 시각. 되돌린 이력은 지우지 않고 화면에서 흐리게 '되돌림'으로 표시한다.
-- old_ref_id / new_ref_id : 담당자(tester/assignee1/assignee2)·업데이트 이동 이력의 대상 id.
--   old_value/new_value 는 이름·버전 문자열이라 동명이인·같은 버전명이면 되돌릴 대상을 특정할 수 없다.
--   이 마이그레이션 이전 이력은 NULL 이며, 그때는 이름·버전이 하나로 특정될 때만 되돌린다.
ALTER TABLE qa_history
    ADD COLUMN old_ref_id  BIGINT      NULL AFTER new_value,
    ADD COLUMN new_ref_id  BIGINT      NULL AFTER old_ref_id,
    ADD COLUMN reverted_at DATETIME(6) NULL AFTER changed_at;
