package com.example.graphrag.repository.graph;

import com.example.graphrag.domain.Group;
import org.springframework.data.neo4j.repository.Neo4jRepository;

public interface GroupRepository extends Neo4jRepository<Group, String> {
}
