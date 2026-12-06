package io.muzoo.ssc.research.repository;

import io.muzoo.ssc.research.domain.Attachment;
import io.muzoo.ssc.research.domain.LogEntry;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AttachmentRepository extends JpaRepository<Attachment, Long> {

    List<Attachment> findByLog(LogEntry log);

    List<Attachment> findByLogOrderByUploadedAtDesc(LogEntry log);
}
