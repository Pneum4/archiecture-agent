package com.example.graphrag.controller;

import com.example.graphrag.domain.Architecture;
import com.example.graphrag.dto.DiagramDetail;
import com.example.graphrag.dto.DiagramSummary;
import com.example.graphrag.dto.PagedResponse;
import com.example.graphrag.repository.graph.ArchitectureRepository;
import com.example.graphrag.repository.graph.GraphQueryRepository;
import com.example.graphrag.service.IngestionService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/diagrams")
@RequiredArgsConstructor
public class DiagramController {

    private final GraphQueryRepository graphQueryRepository;
    private final ArchitectureRepository architectureRepository;
    private final IngestionService ingestionService;

    @GetMapping
    public PagedResponse<DiagramSummary> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {

        if (size > 100) size = 100;
        long skip = (long) page * size;
        long totalElements = graphQueryRepository.countAll();
        long totalPages = totalElements == 0 ? 0 : (totalElements + size - 1) / size;

        List<DiagramSummary> content = graphQueryRepository.findAllPaged(skip, size).stream()
                .map(a -> new DiagramSummary(
                        a.getId(),
                        a.getUsername(),
                        a.getRepo(),
                        a.getLastAttempt(),
                        a.getIngestedAt()))
                .toList();

        return new PagedResponse<>(content, page, size, totalElements, totalPages);
    }

    @GetMapping("/{archId}")
    public DiagramDetail detail(@PathVariable String archId) {
        Architecture architecture = architectureRepository.findById(archId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "아키텍처를 찾을 수 없습니다: " + archId));

        Map<String, Object> counts = graphQueryRepository.countGroupsAndNodes(archId);
        long groupCount = ((Number) counts.getOrDefault("groupCount", 0L)).longValue();
        long nodeCount = ((Number) counts.getOrDefault("nodeCount", 0L)).longValue();
        long edgeCount = graphQueryRepository.countEdges(archId);

        return new DiagramDetail(architecture, groupCount, nodeCount, edgeCount);
    }

    @DeleteMapping("/{archId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String archId) {
        if (!architectureRepository.existsById(archId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "아키텍처를 찾을 수 없습니다: " + archId);
        }
        ingestionService.delete(archId);
    }
}
