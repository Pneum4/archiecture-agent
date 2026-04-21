# 요구사항

## 목표
- Graph RAG 검색 시스템을 spring boot, langchain4j, neo4j를 사용하여 구축하기 위한 코드 작성 계획을 생성해서 파일로 저장.

## 세부 목표
- 아키텍처도 기반 질문에 답변할 수 있는 Graph RAG 시스템 구축
- 아키텍처도는 그룹, 노드, edge로 구성된 그래프 형태의 json 데이터로 표현됨
- 사용자는 아키텍처도에 대한 다양한 질문을 할 수 있으며, 시스템은 해당 질문에 필요한 정보를 제공하여 답변을 생성해야 함

## 사용기술
- spring boot 4.0.5
- langchain4j 1.13.0
- neo4j 

## Graph RAG 시스템 요구사항
- 검색데이터에는 아키텍처도를 그리기 위한 그룹, 노드, edge 정보가 포함되어있다
- 사용자가 아키텍처도 기반 질문을 할 때, 필요한 정보를 ai에게 제공하기 위한 Graph RAG 시스템을 구축하는 것이 목표이다.
- 가능한 질의 예시는 다음과 같다. 아래 첨부된 예시 json 데이터와 관련이 있다.
  - 그룹기반 질의
    - "아키텍처도에서 Client Presentation Layer 그룹의 역할 설명해줘"
    - "아키텍처도에서 Client Presentation Layer 그룹에 포함된 노드 개수 알려줘"
  - 설명 및 구조 질의
    - "아키텍처도에서 Next.js Frontend UI를 설명해줘"
    - "아키텍처도에서 Next.js Frontend UI와 Client API Routes (Next.js)의 관계 설명해줘"
    - "아키텍처도에서 diagram visualization와 관련된 구조를 알려줘"
    - "아키텍처도에서 diagram visualization 구현 방법을 관련된 구조와 연관해서 알려줘"
  - 관계 질의
    - "아키텍처도에서 Verifies user permissions 행위와 관련된 노드 알려줘"
    - "아키텍처도에서 관련된 노드기반으로 Verifies user permissions 행위 설명해줘"

## 검색 데이터 형식
- 검색 데이터는 json으로 제공된다
- json 데이터는 다음과 같은 구조로 되어있다.
```json
{
  "username": "string",
  "repo": "string",
  "attempt": number,
  "graph": {
    "groups": [
      {
        "id": "string",
        "label": "string",
        "description": "string"
      }
    ],
    "nodes": [
      {
        "id": "string",
        "label": "string",
        "type": "string",
        "description": "string",
        "groupId": "string",
        "path": "string",
        "shape": "string"
      }
    ],
    "edges": [
      {
        "from": "string",
        "to": "string",
        "label": "string",
        "description": "string",
        "style": "string"
      }
    ],
    "rawText": "string"
  }
}
```
- 예시 json 데이터는 다음과 같다.
```json
{
  "username": "ahmedkhaleel2004",
  "repo": "gitdiagram",
  "attempt": 2,
  "graph": {
    "groups": [
      {
        "id": "client_presentation",
        "label": "Client Presentation Layer",
        "description": "The user-facing Next.js application responsible for UI rendering and initiating generation requests."
      },
      {
        "id": "backend_core",
        "label": "Generation Backend Core (FastAPI)",
        "description": "The central Python service orchestrating data fetching, AI calls, state management, and validation."
      },
      {
        "id": "external_services",
        "label": "External Services & Data Sources",
        "description": "Third-party APIs and cloud services used for persistence, intelligence, and raw data input."
      }
    ],
    "nodes": [
      {
        "id": "nextjs_frontend",
        "label": "Next.js Frontend UI",
        "type": "Client Application",
        "description": "Renders the interactive user interface, including diagram visualization and repository browsing components.",
        "groupId": "clien t_presentation",
        "path": "src/app",
        "shape": "box"
      },
      {
        "id": "api_routes_client",
        "label": "Client API Routes (Next.js)",
        "type": "API Endpoint",
        "description": "Handles embedded generation calls and data fetching within the Vercel deployment boundary.",
        "groupId": "client_presentation",
        "path": "src/app/api",
        "shape": "box"
      },
      {
        "id": "fastapi_backend",
        "label": "FastAPI Orchestrator",
        "type": "Backend Service",
        "description": "The main entry point for the robust, production-grade generation pipeline.",
        "groupId": "backend_core",
        "path": "backend/app/main.py",
        "shape": "box"
      },
      ...
    ],
    "edges": [
      {
        "from": "nextjs_frontend",
        "to": "api_routes_client",
        "label": "User Request",
        "description": "Initiates the diagram generation process.",
        "style": "solid"
      },
      {
        "from": "api_routes_client",
        "to": "fastapi_backend",
        "label": "Generation Call",
        "description": "Triggers the backend orchestration flow (Production Mode).",
        "style": "solid"
      },
      {
        "from": "fastapi_backend",
        "to": "state_manager",
        "label": "Check Quota/State",
        "description": "Verifies user permissions and usage limits.",
        "style": "solid"
      }, ...
    ],
    "rawText": "{\n  \"groups\": [\n    {\n      \"id\": \"client_presentation
  }
}
```
- 