package com.example.graphrag.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class IngestRequest {

    @NotBlank
    private String username;

    @NotBlank
    private String repo;

    private String attempt;

    @NotNull
    @Valid
    private GraphPayload graph;
}
