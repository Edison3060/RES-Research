package io.muzoo.ssc.research.repository;

import io.muzoo.ssc.research.domain.Engagement;
import io.muzoo.ssc.research.domain.ScopeWarning;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ScopeWarningRepository extends JpaRepository<ScopeWarning, Long> {

    List<ScopeWarning> findByEngagement(Engagement engagement);
}
