package com.example.graphrag.service;

import com.example.graphrag.ai.GraphRagAssistant;
import com.example.graphrag.ai.StreamingGraphRagAssistant;
import com.example.graphrag.dto.QueryResponse;
import com.example.graphrag.dto.SourceRef;
import com.example.graphrag.repository.graph.ArchitectureRepository;
import com.example.graphrag.service.classify.QueryIntent;
import com.example.graphrag.service.classify.RuleBasedQueryClassifier;
import com.example.graphrag.service.retrieve.GraphRetriever;
import com.example.graphrag.service.retrieve.HybridRetriever;
import com.example.graphrag.service.retrieve.VectorRetriever;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class QueryService {

    private final RuleBasedQueryClassifier classifier;
    private final GraphRetriever graphRetriever;
    private final VectorRetriever vectorRetriever;
    private final HybridRetriever hybridRetriever;
    private final GraphRagAssistant assistant;
    private final StreamingGraphRagAssistant streamingAssistant;
    private final ArchitectureRepository architectureRepository;
    private final ObjectMapper objectMapper;

    @Value("${graphrag.retriever.topK:6}")
    private int topK;

    @Value("${graphrag.context.maxTokens:6000}")
    private int maxTokens;

    @Value("${graphrag.context.maxTokensLarge:20000}")
    private int maxTokensLarge;

    private final String TEST_ANSWER = "1. **핵심 답변**  \\n이 프로젝트에서 GitHub 관련 기능은 **GitHub API로부터 저장소의 원시 데이터(메타데이터, 파일 트리, 브랜치, README 등)를 가져오는 “데이터 수집” 파트**로 구성되어 있습니다. 이를 담당하는 컴포넌트는 **GitHub Data Fetching**이며, **API 호출을 통해 GitHub API에서 필요한 정보를 조회**합니다.\\n\\n2. **관련 노드/엣지**  \\n- [N:github_fetcher] GitHub Data Fetching  \\n- [N:github_api] GitHub API  \\n- [E] github_fetcher -- API Call --> github_api  \\n- [E:ahmedkhaleel2004__gitdiagram:e999df0883d6e20e6f9103fad837a8f990cf5695] Fetch Raw Data  \\n\\n3. **주의사항**  \\n- 제공된 컨텍스트에는 **GitHub에서 가져온 데이터를 이후에 어떻게 가공/저장/프론트엔드에 전달하는지**(예: 백엔드 서비스, DB, 캐시, 인증 방식 등)에 대한 정보가 없습니다.";

    public QueryResponse answer(String question, String archId, boolean testMode) {
        String resolvedArchId = resolveArchId(archId);
        QueryIntent intent = classifier.classify(question);
        log.info("Query intent={} archId={} question='{}'", intent, resolvedArchId, question);

        ContextResult ctx = buildContext(intent, resolvedArchId, question);

        int tokenBudget = isLargeIntent(intent) ? maxTokensLarge : maxTokens;
        String wrappedContext = wrapAndTruncate(ctx.rawContext(), tokenBudget);
        boolean truncated = wrappedContext.endsWith("[TRUNCATED]");
        log.info("Context 조립 완료: intent={}, archId={}, contextChars={}, truncated={}, sources={}",
                intent, resolvedArchId, ctx.rawContext().length(), truncated, ctx.sources().size());

        String answer = TEST_ANSWER;
        if(!testMode)
            answer = assistant.ask(wrappedContext, question);

        return QueryResponse.builder()
                .answer(answer)
                .intent(intent)
                .sources(ctx.sources())
                .truncated(truncated)
                .resolvedArchId(resolvedArchId.equals(archId) ? null : resolvedArchId)
                .build();
    }

    public Flux<ServerSentEvent<String>> answerFlux(String question, String archId) {
        String resolvedArchId = resolveArchId(archId);
        QueryIntent intent = classifier.classify(question);
        log.info("SSE Query intent={} archId={} question='{}'", intent, resolvedArchId, question);

        ContextResult ctx = buildContext(intent, resolvedArchId, question);
        int tokenBudget = isLargeIntent(intent) ? maxTokensLarge : maxTokens;
        String wrappedContext = wrapAndTruncate(ctx.rawContext(), tokenBudget);
        boolean truncated = wrappedContext.endsWith("[TRUNCATED]");

        return Flux.<ServerSentEvent<String>>create(sink ->
            streamingAssistant.askStream(wrappedContext, question)
                .onPartialResponse(token -> {
                    if (!sink.isCancelled()) {
                        sink.next(toTokenEvent(token));
                    }
                })
                .onCompleteResponse(response -> {
                    if (!sink.isCancelled()) {
                        sink.next(toDoneEvent(intent, ctx.sources(), truncated));
                        sink.complete();
                    }
                })
                .onError(throwable -> {
                    log.error("SSE 스트리밍 오류", throwable);
                    if (!sink.isCancelled()) {
                        sink.next(toErrorEvent());
                        sink.complete();
                    }
                })
                .start()
        ).subscribeOn(Schedulers.boundedElastic());
    }

    private ServerSentEvent<String> toTokenEvent(String token) {
        try {
            return ServerSentEvent.<String>builder()
                    .data(objectMapper.writeValueAsString(Map.of("type", "token", "content", token)))
                    .build();
        } catch (JsonProcessingException e) {
            return ServerSentEvent.<String>builder()
                    .data("{\"type\":\"token\",\"content\":\"\"}")
                    .build();
        }
    }

    private ServerSentEvent<String> toDoneEvent(QueryIntent intent, List<SourceRef> sources, boolean truncated) {
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("type", "done");
            payload.put("intent", intent.name());
            payload.put("sources", sources);
            payload.put("truncated", truncated);
            return ServerSentEvent.<String>builder()
                    .data(objectMapper.writeValueAsString(payload))
                    .build();
        } catch (JsonProcessingException e) {
            return ServerSentEvent.<String>builder()
                    .data("{\"type\":\"done\"}")
                    .build();
        }
    }

    private ServerSentEvent<String> toErrorEvent() {
        return ServerSentEvent.<String>builder()
                .data("{\"type\":\"error\",\"message\":\"서버 오류가 발생했습니다\"}")
                .build();
    }

    // ── archId 해석 ──────────────────────────────────────────────────────────

    String resolveArchId(String archId) {
        if (archId != null && !archId.isBlank()) {
            return archId;
        }
        List<?> all = architectureRepository.findAll();
        if (all.size() == 1) {
            String resolved = ((com.example.graphrag.domain.Architecture) all.get(0)).getId();
            log.info("archId 생략 → 자동 채택: {}", resolved);
            return resolved;
        }
        if (all.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "{\"error\":{\"code\":\"ARCHID_REQUIRED\",\"message\":\"적재된 아키텍처가 없습니다.\"}}");
        }
        List<String> ids = all.stream()
                .map(a -> ((com.example.graphrag.domain.Architecture) a).getId())
                .toList();
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "{\"error\":{\"code\":\"ARCHID_REQUIRED\",\"availableArchIds\":" + ids + "}}");
    }

    // ── Intent 라우팅 & 컨텍스트 조립 ────────────────────────────────────────

    private ContextResult buildContext(QueryIntent intent, String archId, String question) {
        return switch (intent) {
            case GROUP_ROLE -> {
                String ctx = graphRetriever.groupRole(archId, question);
                yield new ContextResult(ctx, sourcesFromGraph(ctx, "group"));
            }
            case GROUP_COUNT -> {
                String ctx = graphRetriever.countNodesInGroup(archId, question);
                yield new ContextResult(ctx, sourcesFromGraph(ctx, "group"));
            }
            case NODE_DESCRIBE -> {
                List<VectorRetriever.ScoredResult> hits = hybridRetriever.retrieve(archId, question);
                yield buildFromHits(hits);
            }
            case NODE_PAIR_RELATION -> {
                List<VectorRetriever.ScoredResult> hits = hybridRetriever.retrieve(archId, question);
                yield buildFromHits(hits);
            }
            case STRUCTURE_TOPIC, IMPLEMENTATION_TOPIC -> {
                String snapshot = graphRetriever.fullArchitectureSnapshot(archId);
                boolean fits = estimateTokens(snapshot) <= maxTokensLarge;
                if (fits) {
                    yield new ContextResult(snapshot, List.of());
                }
                // 폴백: VectorRetriever
                log.warn("fullArchitectureSnapshot 토큰 초과 → VectorRetriever 폴백");
                List<VectorRetriever.ScoredResult> hits = vectorRetriever.findSimilarNodes(archId, question);
                yield buildFromHits(hits);
            }
            case EDGE_BEHAVIOR_NODES, EDGE_BEHAVIOR_EXPLAIN -> {
                List<VectorRetriever.ScoredResult> edgeHits = vectorRetriever.findSimilarEdges(archId, question);
                List<VectorRetriever.ScoredResult> nodeHits = vectorRetriever.findSimilarNodes(archId, question);
                List<VectorRetriever.ScoredResult> combined = new ArrayList<>();
                combined.addAll(edgeHits);
                combined.addAll(nodeHits);
                yield buildFromHits(combined);
            }
            case HUB_NODES -> {
                String ctx = graphRetriever.findHubNodes(archId, topK);
                yield new ContextResult(ctx, List.of());
            }
            case FLOW_TRACE -> {
                String ctx = graphRetriever.traceFlow(archId, question);
                yield new ContextResult(ctx, List.of());
            }
            case FALLBACK -> {
                List<VectorRetriever.ScoredResult> hits = hybridRetriever.retrieve(archId, question);
                yield buildFromHits(hits);
            }
        };
    }

    // ── 헬퍼 ─────────────────────────────────────────────────────────────────

    private ContextResult buildFromHits(List<VectorRetriever.ScoredResult> hits) {
        StringBuilder sb = new StringBuilder();
        List<SourceRef> sources = new ArrayList<>();
        for (VectorRetriever.ScoredResult hit : hits) {
            String snippet = truncateDescription(hit.snippet());
            sb.append(String.format("[%s:%s] %s\n  %s\n",
                    hit.type().toUpperCase().charAt(0), hit.id(), hit.label(), snippet));
            sources.add(new SourceRef(hit.type(), hit.id(), hit.label(), snippet));
        }
        return new ContextResult(sb.toString(), sources);
    }

    private List<SourceRef> sourcesFromGraph(String ctx, String type) {
        // GraphRetriever 결과는 단일 텍스트 — SourceRef로 변환
        if (ctx == null || ctx.isBlank()) return List.of();
        return List.of(new SourceRef(type, "", "", truncateDescription(ctx)));
    }

    private String wrapAndTruncate(String rawContext, int tokenLimit) {
        // 단순 문자 수 근사: 4문자 ≈ 1 토큰
        int charLimit = tokenLimit * 4;
        String body = rawContext;
        boolean truncated = false;
        if (body.length() > charLimit) {
            body = body.substring(0, charLimit);
            truncated = true;
        }
        // <context> 래핑은 시스템 프롬프트 템플릿({{context}})이 담당하므로 여기선 raw content만 반환
        return truncated ? body + "\n[TRUNCATED]" : body;
    }

    private String truncateDescription(String text) {
        if (text == null) return "";
        return text.length() > 2000 ? text.substring(0, 2000) : text;
    }

    private int estimateTokens(String text) {
        return text == null ? 0 : text.length() / 4;
    }

    private boolean isLargeIntent(QueryIntent intent) {
        return intent == QueryIntent.STRUCTURE_TOPIC
                || intent == QueryIntent.IMPLEMENTATION_TOPIC
                || intent == QueryIntent.HUB_NODES
                || intent == QueryIntent.FLOW_TRACE;
    }

    private record ContextResult(String rawContext, List<SourceRef> sources) {}
}
