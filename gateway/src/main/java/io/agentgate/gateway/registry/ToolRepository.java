package io.agentgate.gateway.registry;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ToolRepository extends JpaRepository<Tool, String> {
    List<Tool> findByMcpServerId(String mcpServerId);
}
