package io.muzoo.ssc.research.web.dto;

import io.muzoo.ssc.research.domain.ReportFormat;
import jakarta.validation.constraints.NotNull;

public record ExportRequest(
    @NotNull ReportFormat format,
    Boolean includeExported
) {
}
