-- =====================================================================
-- GraphRAG pgvector schema (Phase 6)
-- - PostgreSQL 18 + pgvector 0.8.2
-- - 애플리케이션: ddl-auto=none + spring.sql.init.mode=always
--                + spring.jpa.defer-datasource-initialization=true
-- - 인덱스/컬럼의 단일 정답 소스. EmbeddingEntity 는 @Index 미선언.
-- =====================================================================

CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE IF NOT EXISTS graphrag_embeddings (
    id           uuid          PRIMARY KEY,
    arch_id      varchar(255)  NOT NULL,
    kind         varchar(32)   NOT NULL,
    ref_id       varchar(512)  NOT NULL,
    label        varchar(512),
    content      text          NOT NULL,
    embedding    vector(3072)  NOT NULL,
    created_at   timestamptz   NOT NULL DEFAULT now()
);

-- arch_id + kind: 검색·삭제 경로 모두의 첫 필터.
CREATE INDEX IF NOT EXISTS idx_embedding_arch_kind
    ON graphrag_embeddings (arch_id, kind);

-- ref_id: 디버그·하이드레이션 역방향 조회.
CREATE INDEX IF NOT EXISTS idx_embedding_ref_id
    ON graphrag_embeddings (ref_id);

-- 참고: vector 컬럼의 HNSW/IVFFlat 은 vector(2000) 상한 때문에 3072차원에서
-- 직접 생성 불가. 초기에는 arch_id 필터로 후보를 축소 후 플랫 스캔(<=>) 으로 Top-K.
-- 향후 halfvec(3072) + HNSW 전환은 별도 Phase.
