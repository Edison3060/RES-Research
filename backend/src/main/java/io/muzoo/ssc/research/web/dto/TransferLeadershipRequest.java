package io.muzoo.ssc.research.web.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record TransferLeadershipRequest(
    @NotNull @Positive Long newLeaderId
) {
}
