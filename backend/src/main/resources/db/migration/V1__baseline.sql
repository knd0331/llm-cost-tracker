-- =============================================
-- V1 베이스라인 마이그레이션
-- 엔티티는 P1에서 추가됨. Flyway가 최소 1개 마이그레이션을
-- 필요로 하므로 schema_version 메타 테이블을 생성한다.
-- ddl-auto=validate 는 JPA 엔티티가 없으면 통과한다.
-- =============================================

-- 스키마 버전 기록용 테이블 (향후 운영 추적 용도)
CREATE TABLE IF NOT EXISTS schema_version_log (
    id          SERIAL PRIMARY KEY,
    version     VARCHAR(50)  NOT NULL,
    description VARCHAR(200) NOT NULL,
    applied_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

INSERT INTO schema_version_log (version, description)
VALUES ('1', 'baseline — P0 bootstrap, 도메인 테이블은 P1에서 추가 예정');
