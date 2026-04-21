package com.example.graphrag.controller;

import com.example.graphrag.dto.QueryResponse;
import com.example.graphrag.dto.SourceRef;
import com.example.graphrag.service.QueryService;
import com.example.graphrag.service.classify.QueryIntent;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(QueryController.class)
class QueryControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private QueryService queryService;

    @Test
    void query_returnsResponse() throws Exception {
        QueryResponse response = QueryResponse.builder()
                .answer("Client Presentation Layer는 사용자 인터페이스를 담당합니다.")
                .intent(QueryIntent.GROUP_ROLE)
                .sources(List.of(new SourceRef("group", "client_presentation", "Client Presentation Layer", "UI 담당")))
                .truncated(false)
                .resolvedArchId(null)
                .build();

        when(queryService.answer(eq("Client Presentation Layer 그룹의 역할은?"), eq("alice__myrepo")))
                .thenReturn(response);

        mockMvc.perform(post("/api/v1/query")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "question", "Client Presentation Layer 그룹의 역할은?",
                                "archId", "alice__myrepo"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").isNotEmpty())
                .andExpect(jsonPath("$.intent").value("GROUP_ROLE"))
                .andExpect(jsonPath("$.sources[0].type").value("group"))
                .andExpect(jsonPath("$.truncated").value(false));
    }

    @Test
    void query_missingQuestion_returns400() throws Exception {
        mockMvc.perform(post("/api/v1/query")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("archId", "alice__myrepo"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void query_archIdOmitted_autoResolved() throws Exception {
        QueryResponse response = QueryResponse.builder()
                .answer("자동 채택된 아키텍처 답변")
                .intent(QueryIntent.FALLBACK)
                .sources(List.of())
                .truncated(false)
                .resolvedArchId("alice__myrepo")
                .build();

        when(queryService.answer(any(), eq(null))).thenReturn(response);

        mockMvc.perform(post("/api/v1/query")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("question", "아키텍처를 설명해줘"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resolvedArchId").value("alice__myrepo"));
    }

    @Test
    void query_archIdOmitted_multipleArchs_returns400() throws Exception {
        when(queryService.answer(any(), eq(null)))
                .thenThrow(new ResponseStatusException(
                        org.springframework.http.HttpStatus.BAD_REQUEST, "ARCHID_REQUIRED"));

        mockMvc.perform(post("/api/v1/query")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("question", "질의"))))
                .andExpect(status().isBadRequest());
    }
}
