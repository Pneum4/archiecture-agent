package com.example.graphrag.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class QueryRequest {

    @NotBlank
    private String question;

    private String archId; // null/blank 허용 — 생략 시 resolveArchId() 자동 채택
}
