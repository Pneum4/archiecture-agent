package com.example.graphrag.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
public class GraphPayload {

    @NotNull
    @Valid
    private List<GroupDto> groups = new ArrayList<>();

    @NotNull
    @Valid
    private List<NodeDto> nodes = new ArrayList<>();

    @NotNull
    @Valid
    private List<EdgeDto> edges = new ArrayList<>();

    private String rawText;

    @Getter
    @Setter
    public static class GroupDto {
        private String id;
        private String label;
        private String description;
    }

    @Getter
    @Setter
    public static class NodeDto {
        private String id;
        private String groupId;
        private String label;
        private String type;
        private String description;
        private String path;
        private String shape;
    }

    @Getter
    @Setter
    public static class EdgeDto {
        private String id;
        private String from;
        private String to;
        private String label;
        private String description;
        private String style;
    }
}
