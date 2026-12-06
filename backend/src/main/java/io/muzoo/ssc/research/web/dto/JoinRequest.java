package io.muzoo.ssc.research.web.dto;

import jakarta.validation.constraints.NotBlank;

public record JoinRequest(
    @NotBlank String code
) {
}
