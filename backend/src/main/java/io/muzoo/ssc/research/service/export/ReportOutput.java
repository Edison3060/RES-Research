package io.muzoo.ssc.research.service.export;

public record ReportOutput(
    byte[] content,
    String contentType,
    String filename
) {
}
