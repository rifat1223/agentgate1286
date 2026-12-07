package io.agentgate.gateway.approval;

import java.time.Instant;
import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ApprovalRepository extends JpaRepository<ApprovalRequest, String> {

    Page<ApprovalRequest> findByStatus(ApprovalStatus status, Pageable pageable);

    List<ApprovalRequest> findByStatusAndExpiresAtBefore(ApprovalStatus status, Instant cutoff);

    List<ApprovalRequest> findByStatus(ApprovalStatus status);

    long countByStatus(ApprovalStatus status);
}
