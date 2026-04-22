package com.example.graphrag.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.data.neo4j.repository.config.EnableNeo4jRepositories;

@Configuration
@EnableNeo4jRepositories(
    basePackages = "com.example.graphrag.repository.graph",
    transactionManagerRef = "neo4jTransactionManager"
)
@EnableJpaRepositories(
    basePackages = "com.example.graphrag.repository.embedding",
    transactionManagerRef = "jpaTransactionManager",
    entityManagerFactoryRef = "entityManagerFactory"
)
public class RepositoriesConfig {
}
