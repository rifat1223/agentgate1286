package io.agentgate.gateway.policy;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PolicyVersionRepository extends JpaRepository<PolicyVersion, Integer> {

    Optional<PolicyVersion> findFirstByStatus(PolicyStatus status);

    List<PolicyVersion> findByStatus(PolicyStatus status);

    @Query("select coalesce(max(p.version), 0) from PolicyVersion p")
    int maxVersion();
}
