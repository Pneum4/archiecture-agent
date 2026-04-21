---
name: GraphRAG Project Stack
description: 프로젝트 기술 스택, 루트 패키지, 계층 구조 패턴 정보
type: project
---

Spring Boot 4.0.5 / Java 17 / Gradle 프로젝트. 루트 패키지는 `com.example.graphrag`.

**Why:** build.gradle에서 확인. group=`com.example`, rootProject.name=`graphrag`.

**How to apply:** 신규 파일 생성 시 패키지 선언은 `com.example.graphrag.<layer>` 형식. 현재 controller 패키지 신규 생성 예정(기존 없음). 주요 의존성: spring-boot-starter-webmvc, spring-boot-starter-data-neo4j, LangChain4j 1.13.0, Lombok.

Neo4j 연결 설정이 없으면 기동 실패 가능성 있음 — 새 기능 테스트 시 Neo4j 연결 설정 여부를 먼저 확인할 것.
