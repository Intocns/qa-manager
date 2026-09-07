-- 시드 계정(V2, 비밀번호 1234) 비활성화.
--
-- V2 는 데모용 계정 5개를 만들고 V15 가 전원을 ADMIN 으로 승격하므로, 운영 설치본에도
-- 공개된 비밀번호의 관리자 계정이 남아 있었다. 비밀번호가 아직 시드 해시 그대로인 계정만 소프트 삭제한다 —
-- 이미 비밀번호를 바꿔 실제로 쓰고 있는 계정은 건드리지 않는다.
-- (V2 파일 자체는 Flyway 체크섬 검증 때문에 수정하지 않는다.)
--
-- 새 설치에서는 V2 직후 이 마이그레이션이 실행되어 시드 계정이 활성화된 적 없이 끝난다.
-- 활성 관리자가 0명이 되면 부팅 시 InitialAdminBootstrap 이 초기 관리자 계정을 만든다 (INITIAL_ADMIN_* 환경변수).
UPDATE team_member
SET deleted_at = NOW(6)
WHERE deleted_at IS NULL
  AND username IN ('kimminjun', 'parkseoyeon', 'leedoyoon', 'choijiu', 'jeonghyunwoo')
  AND password_hash IN (
    '$2a$10$XDw.4TMu61GRZQZaagpBO./QDGwXTGB.q5Xgmrt3xjd1Ifg3pFiRC',
    '$2a$10$lKGJU2v7oP.D58VNLxApdu9yEYZRGZCSq.ISnjPMkwh9Iq5V79DQe',
    '$2a$10$.IRn1ZVhbKzPajTYDyhjE.o1GEo5QMF4MVS/eGIgX13HFdfunvK3e',
    '$2a$10$MXCzhzGxbcjXkkh7Vr/R2eMaOd9JGXRNBvBCIBCoG1it6D0pX1P1W',
    '$2a$10$6mMc4Ehg8ynvXMf9CpTSR.89I8pvz/MO07NRcyCwE1eN4/Ivoyu3i'
  );
