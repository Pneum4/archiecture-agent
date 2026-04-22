package com.example.graphrag.ai.embedding;

import dev.langchain4j.store.embedding.filter.Filter;
import dev.langchain4j.store.embedding.filter.comparison.IsEqualTo;
import dev.langchain4j.store.embedding.filter.logical.And;
import org.junit.jupiter.api.Test;
import org.postgresql.util.PGobject;

import static com.example.graphrag.ai.embedding.JpaEmbeddingStoreAdapter.FilterKeys;
import static com.example.graphrag.ai.embedding.JpaEmbeddingStoreAdapter.parseEqualFilters;
import static com.example.graphrag.ai.embedding.JpaEmbeddingStoreAdapter.toPgVector;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JpaEmbeddingStoreAdapterTest {

    @Test
    void parseEqualFilters_singleArchId() {
        Filter filter = new IsEqualTo("archId", "alice__repo");
        FilterKeys keys = parseEqualFilters(filter);

        assertThat(keys.archId()).isEqualTo("alice__repo");
        assertThat(keys.kind()).isNull();
    }

    @Test
    void parseEqualFilters_andArchIdAndKind() {
        Filter filter = new And(
                new IsEqualTo("archId", "alice__repo"),
                new IsEqualTo("kind", "node")
        );
        FilterKeys keys = parseEqualFilters(filter);

        assertThat(keys.archId()).isEqualTo("alice__repo");
        assertThat(keys.kind()).isEqualTo("node");
    }

    @Test
    void parseEqualFilters_nestedAnd() {
        Filter filter = new And(
                new And(
                        new IsEqualTo("archId", "alice__repo"),
                        new IsEqualTo("kind", "edge")
                ),
                new IsEqualTo("archId", "alice__repo")
        );
        FilterKeys keys = parseEqualFilters(filter);

        assertThat(keys.archId()).isEqualTo("alice__repo");
        assertThat(keys.kind()).isEqualTo("edge");
    }

    @Test
    void parseEqualFilters_nullFilter_returnsNulls() {
        FilterKeys keys = parseEqualFilters(null);

        assertThat(keys.archId()).isNull();
        assertThat(keys.kind()).isNull();
    }

    @Test
    void parseEqualFilters_unsupportedKey_throws() {
        Filter filter = new IsEqualTo("unknownKey", "value");

        assertThatThrownBy(() -> parseEqualFilters(filter))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("unsupported filter key");
    }

    @Test
    void toPgVector_correctFormat() throws Exception {
        float[] vec = {0.1f, 0.2f, 0.3f};
        Object result = toPgVector(vec);

        assertThat(result).isInstanceOf(PGobject.class);
        PGobject pg = (PGobject) result;
        assertThat(pg.getType()).isEqualTo("vector");
        assertThat(pg.getValue()).startsWith("[").endsWith("]");
        assertThat(pg.getValue()).contains("0.1").contains("0.2").contains("0.3");
    }

    @Test
    void toPgVector_nonFiniteValue_throws() {
        float[] vec = {0.1f, Float.NaN, 0.3f};

        assertThatThrownBy(() -> toPgVector(vec))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("non-finite");
    }
}
