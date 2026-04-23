package com.example.graphrag.dto;

import com.example.graphrag.service.classify.QueryIntent;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

@Getter
@Builder
public class QueryResponse {
    private final String answer;
    private final QueryIntent intent;
    private final List<SourceRef> sources;
    private final boolean truncated;
    private final String resolvedArchId; // archId 생략 시 자동 채택된 값 (정보 제공용)
}
