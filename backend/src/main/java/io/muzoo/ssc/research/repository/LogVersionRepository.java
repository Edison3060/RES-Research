package io.muzoo.ssc.research.repository;

import io.muzoo.ssc.research.domain.LogEntry;
import io.muzoo.ssc.research.domain.LogVersion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface LogVersionRepository extends JpaRepository<LogVersion, Long> {

    List<LogVersion> findByLogOrderByVersionNumberAsc(LogEntry log);

    Optional<LogVersion> findTopByLogOrderByVersionNumberDesc(LogEntry log);
}
