package io.agentgate.gateway.killswitch;

import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface KillSwitchRepository extends JpaRepository<KillSwitch, Long> {
    List<KillSwitch> findByActiveTrue();

    Page<KillSwitch> findByActive(boolean active, Pageable pageable);
}
