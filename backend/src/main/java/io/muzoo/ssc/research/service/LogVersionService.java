package io.muzoo.ssc.research.service;

import io.muzoo.ssc.research.domain.LogEntry;
import io.muzoo.ssc.research.domain.LogSnapshot;
import io.muzoo.ssc.research.domain.LogVersion;
import io.muzoo.ssc.research.repository.LogVersionRepository;
import io.muzoo.ssc.research.web.dto.LogVersionSummary;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional
public class LogVersionService {

    private final LogVersionRepository versionRepository;
    private final EntityManager entityManager;

    public LogVersionService(LogVersionRepository versionRepository, EntityManager entityManager) {
        this.versionRepository = versionRepository;
        this.entityManager = entityManager;
    }

    public void snapshot(LogEntry log, Long editedById) {
        entityManager.lock(log, LockModeType.PESSIMISTIC_WRITE);
        int nextVersion = versionRepository.findTopByLogOrderByVersionNumberDesc(log)
            .map(version -> version.getVersionNumber() + 1)
            .orElse(1);
        LogVersion version = LogVersion.builder()
            .log(log)
            .versionNumber(nextVersion)
            .snapshot(LogSnapshot.from(log).toMap())
            .editedById(editedById)
            .build();
        versionRepository.save(version);
    }

    @Transactional(readOnly = true)
    public List<LogVersionSummary> historyFor(LogEntry log) {
        return versionRepository.findByLogOrderByVersionNumberAsc(log).stream()
            .map(LogVersionSummary::from)
            .toList();
    }
}
