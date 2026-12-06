package io.muzoo.ssc.research.service;

import io.muzoo.ssc.research.domain.Attachment;
import io.muzoo.ssc.research.domain.LogEntry;
import io.muzoo.ssc.research.domain.ReviewState;
import io.muzoo.ssc.research.domain.User;
import io.muzoo.ssc.research.repository.AttachmentRepository;
import io.muzoo.ssc.research.repository.LogEntryRepository;
import io.muzoo.ssc.research.web.dto.AttachmentResponse;
import io.muzoo.ssc.research.web.exception.ConflictException;
import io.muzoo.ssc.research.web.exception.NotFoundException;
import org.apache.tika.Tika;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.UUID;

@Service
@Transactional
public class AttachmentService {

    private static final List<String> ALLOWED_TYPES = List.of(
        "image/png", "image/jpeg", "image/gif", "image/webp"
    );

    private final AttachmentRepository attachmentRepository;
    private final LogEntryRepository logRepository;
    private final MembershipService membershipService;
    private final Path storageDir;
    private final Tika tika = new Tika();

    public AttachmentService(
        AttachmentRepository attachmentRepository,
        LogEntryRepository logRepository,
        MembershipService membershipService,
        @Value("${research.storage.dir:./attachments}") String storageDir
    ) {
        this.attachmentRepository = attachmentRepository;
        this.logRepository = logRepository;
        this.membershipService = membershipService;
        this.storageDir = Paths.get(storageDir);
    }

    public AttachmentResponse upload(UUID logId, MultipartFile file, User uploader) {
        LogEntry log = logRepository.findById(logId)
            .orElseThrow(() -> new NotFoundException("Log not found"));
        membershipService.assertMember(log.getEngagement(), uploader);

        boolean isLeader = membershipService.isLeader(log.getEngagement(), uploader);
        boolean isAuthor = log.getAuthor().getId().equals(uploader.getId());

        if (!isLeader && !isAuthor) {
            throw new ConflictException("You can only upload attachments to your own logs");
        }

        if (log.getReviewState() != ReviewState.DRAFT) {
            throw new ConflictException("Only draft logs can have attachments uploaded");
        }

        String detectedType;
        try {
            detectedType = tika.detect(file.getBytes());
        } catch (IOException e) {
            throw new ConflictException("Could not read file");
        }

        if (!ALLOWED_TYPES.contains(detectedType)) {
            throw new ConflictException("Only image files are allowed (PNG, JPEG, GIF, WebP). Detected: " + detectedType);
        }

        String originalFilename = file.getOriginalFilename();
        if (originalFilename == null || originalFilename.isBlank()) {
            originalFilename = "upload";
        }
        String safeFilename = originalFilename.replaceAll("[^a-zA-Z0-9.\\-]", "_");
        String storedFilename = UUID.randomUUID() + "-" + safeFilename;

        Long engagementId = log.getEngagement().getId();
        Path logDir = storageDir.resolve(String.valueOf(engagementId)).resolve(String.valueOf(logId));
        Path destination = logDir.resolve(storedFilename);

        try {
            Files.createDirectories(logDir);
            Files.copy(file.getInputStream(), destination);
        } catch (IOException e) {
            throw new ConflictException("Could not store file");
        }

        String relativePath = engagementId + "/" + logId + "/" + storedFilename;
        Attachment attachment = Attachment.builder()
            .log(log)
            .filename(originalFilename)
            .storagePath(relativePath)
            .mimeType(detectedType)
            .size(file.getSize())
            .uploadedById(uploader.getId())
            .build();
        attachment = attachmentRepository.save(attachment);

        return AttachmentResponse.from(attachment);
    }

    @Transactional(readOnly = true)
    public List<AttachmentResponse> listForLog(UUID logId, User viewer) {
        LogEntry log = logRepository.findById(logId)
            .orElseThrow(() -> new NotFoundException("Log not found"));
        membershipService.assertMember(log.getEngagement(), viewer);
        return attachmentRepository.findByLogOrderByUploadedAtDesc(log).stream()
            .map(AttachmentResponse::from)
            .toList();
    }

    @Transactional(readOnly = true)
    public AttachmentFile loadFile(UUID logId, Long attachmentId, User viewer) {
        LogEntry log = logRepository.findById(logId)
            .orElseThrow(() -> new NotFoundException("Log not found"));
        membershipService.assertMember(log.getEngagement(), viewer);

        Attachment attachment = attachmentRepository.findById(attachmentId)
            .orElseThrow(() -> new NotFoundException("Attachment not found"));
        if (!attachment.getLog().getId().equals(log.getId())) {
            throw new NotFoundException("Attachment not found");
        }

        return readFile(attachment);
    }

    @Transactional(readOnly = true)
    public List<AttachmentFile> loadImagesForLog(LogEntry log) {
        return attachmentRepository.findByLogOrderByUploadedAtDesc(log).stream()
            .filter(a -> a.getMimeType() != null && a.getMimeType().startsWith("image/"))
            .map(this::readFile)
            .toList();
    }

    private AttachmentFile readFile(Attachment attachment) {
        try {
            Path relativePath = Path.of(attachment.getStoragePath());
            LogEntry log = attachment.getLog();
            Path logDir = Path.of(log.getEngagement().getId().toString(), log.getId().toString());
            if (!relativePath.equals(relativePath.normalize()) || !logDir.equals(relativePath.getParent())) {
                throw new NotFoundException("File not found on disk");
            }

            Path path = storageDir.toRealPath().resolve(relativePath);
            if (!path.equals(path.toRealPath()) || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                throw new NotFoundException("File not found on disk");
            }

            try (InputStream content = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
                return new AttachmentFile(attachment.getFilename(), attachment.getMimeType(), content.readAllBytes());
            }
        } catch (InvalidPathException | NoSuchFileException e) {
            throw new NotFoundException("File not found on disk");
        } catch (IOException e) {
            throw new ConflictException("Could not read file");
        }
    }

    public record AttachmentFile(String filename, String mimeType, byte[] content) {
    }
}
