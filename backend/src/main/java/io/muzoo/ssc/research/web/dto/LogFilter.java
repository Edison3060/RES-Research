package io.muzoo.ssc.research.web.dto;

import io.muzoo.ssc.research.domain.ActivityType;
import io.muzoo.ssc.research.domain.Outcome;
import io.muzoo.ssc.research.domain.ReviewState;

public record LogFilter(
    Long authorId,
    ActivityType activityType,
    Outcome outcome,
    ReviewState reviewState,
    String search
) {
}
