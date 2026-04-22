package com.example.graphrag.repository.graph;

import com.example.graphrag.domain.Architecture;
import org.springframework.data.neo4j.repository.Neo4jRepository;

import java.util.Optional;

public interface ArchitectureRepository extends Neo4jRepository<Architecture, String> {

    Optional<Architecture> findByUsernameAndRepo(String username, String repo);
}
