package com.example.graphrag.controller;

import com.example.graphrag.dto.QueryRequest;
import com.example.graphrag.dto.QueryResponse;
import com.example.graphrag.service.QueryService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class QueryController {

    private final QueryService queryService;

    @PostMapping("/query/http")
    public QueryResponse queryHttp(@Valid @RequestBody QueryRequest request) {
        return queryService.answer(request.getQuestion(), request.getArchId(), false);
    }

    @PostMapping(value = "/query", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> query(@Valid @RequestBody QueryRequest request) {
        return queryService.answerFlux(request.getQuestion(), request.getArchId());
    }

    @PostMapping("/query/test")
    public QueryResponse queryTest(@Valid @RequestBody QueryRequest request) {
        request.setQuestion("이 프로젝트의 github 관련된 부분 설명해주세요");
        request.setArchId("ahmedkhaleel2004__gitdiagram");
        return queryService.answer(request.getQuestion(), request.getArchId(), true);
    }
}
