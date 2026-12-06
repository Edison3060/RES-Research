package io.muzoo.ssc.research.web.dto;

import io.muzoo.ssc.research.domain.ReviewAction;
import jakarta.validation.constraints.NotNull;

public record TransitionRequest(
    @NotNull ReviewAction action,
    String comment
) {
}
