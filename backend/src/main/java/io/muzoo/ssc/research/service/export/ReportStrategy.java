package io.muzoo.ssc.research.service.export;

import io.muzoo.ssc.research.domain.ReportFormat;

public interface ReportStrategy {

    ReportFormat format();

    ReportOutput generate(EngagementReportData data);
}
