package io.muzoo.ssc.research.repository;

import io.muzoo.ssc.research.domain.Engagement;
import io.muzoo.ssc.research.domain.EngagementStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface EngagementRepository extends JpaRepository<Engagement, Long> {

    List<Engagement> findByStatus(EngagementStatus status);
}
