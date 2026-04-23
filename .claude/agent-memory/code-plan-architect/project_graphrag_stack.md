---
name: GraphRAG 프로젝트 기술 스택
description: GraphRAG Spring Boot 프로젝트의 핵심 기술 스택 및 의존성 정보
type: project
---

Spring Boot 3.5.x (Servlet 기반, spring-boot-starter-web, WebFlux 없음), Java 21, Gradle 빌드.
LangChain4j 1.13.0 (`langchain4j`, `langchain4j-open-ai`).
DB: Neo4j(그래프), PostgreSQL + pgvector(임베딩).
LLM: gms.ssafy.io 프록시를 통한 gpt-5.2 (OpenAI 호환 API).
임베딩: OpenAI text-embedding-3-large (직접 호출).

**Why:** 프로젝트 특성상 WebFlux를 사용하지 않으므로 SSE는 SseEmitter(Spring MVC 내장)로 처리해야 함.
**How to apply:** 스트리밍, 비동기 처리 계획 수립 시 WebFlux/Reactor 대신 SseEmitter + @Async 조합으로 설계할 것.
