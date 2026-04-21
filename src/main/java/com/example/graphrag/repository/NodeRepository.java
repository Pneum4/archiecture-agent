package com.example.graphrag.repository;

import com.example.graphrag.domain.NodeEntity;
import org.springframework.data.neo4j.repository.Neo4jRepository;

public interface NodeRepository extends Neo4jRepository<NodeEntity, String> {
}
