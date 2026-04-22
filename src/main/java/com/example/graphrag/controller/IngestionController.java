package com.example.graphrag.controller;

import com.example.graphrag.dto.IngestRequest;
import com.example.graphrag.service.IngestionService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class IngestionController {

    private final IngestionService ingestionService;
    private final ResourceLoader resourceLoader;
    private final ObjectMapper objectMapper;

    @PostMapping("/ingest")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Map<String, Object> ingest(@Valid @RequestBody IngestRequest request) {
        return ingestionService.ingest(request);
    }

    @PostMapping("/ingest/test")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Map<String, Object> ingest() throws IOException {
        // 1. 프로젝트 루트의 test-data 폴더 내 파일을 Resource로 읽어옴
        // "file:" 접두사를 사용하면 프로젝트 루트 경로를 기준으로 탐색합니다.
        Resource resource = resourceLoader.getResource("file:test-data/test_diagram.json");

        // 2. JSON 파일을 IngestRequest 객체로 역직렬화
        IngestRequest request = objectMapper.readValue(resource.getInputStream(), IngestRequest.class);

        // 3. 서비스 레이어 호출
        return ingestionService.ingest(request);
    }
}
