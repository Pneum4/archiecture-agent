package com.example.graphrag.dto;

import com.example.graphrag.domain.Architecture;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class DiagramDetail {
    private final Architecture architecture;
    private final long groupCount;
    private final long nodeCount;
    private final long edgeCount;
}
