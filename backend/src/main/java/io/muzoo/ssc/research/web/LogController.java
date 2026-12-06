package io.muzoo.ssc.research.web;

import io.muzoo.ssc.research.domain.ActivityType;
import io.muzoo.ssc.research.domain.Outcome;
import io.muzoo.ssc.research.domain.ReviewState;
import io.muzoo.ssc.research.domain.User;
import io.muzoo.ssc.research.security.CurrentUser;
import io.muzoo.ssc.research.service.LogReviewService;
import io.muzoo.ssc.research.service.LogService;
import io.muzoo.ssc.research.web.dto.LogCreateRequest;
import io.muzoo.ssc.research.web.dto.LogDetail;
import io.muzoo.ssc.research.web.dto.LogFilter;
import io.muzoo.ssc.research.web.dto.LogSummary;
import io.muzoo.ssc.research.web.dto.LogUpdateRequest;
import io.muzoo.ssc.research.web.dto.LogVersionSummary;
import io.muzoo.ssc.research.web.dto.TransitionRequest;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

@RestController
public class LogController {

    private final LogService logService;
    private final LogReviewService logReviewService;

    public LogController(LogService logService, LogReviewService logReviewService) {
        this.logService = logService;
        this.logReviewService = logReviewService;
    }

    @PostMapping("/api/engagements/{engagementId}/logs")
    public ResponseEntity<LogDetail> create(
        @PathVariable Long engagementId,
        @Valid @RequestBody LogCreateRequest request,
        @CurrentUser User currentUser
    ) {
        return ResponseEntity.ok(logService.create(engagementId, request, currentUser));
    }

    @GetMapping("/api/engagements/{engagementId}/logs")
    public ResponseEntity<Map<String, Object>> list(
        @PathVariable Long engagementId,
        @RequestParam(required = false) Long authorId,
        @RequestParam(required = false) ActivityType activityType,
        @RequestParam(required = false) Outcome outcome,
        @RequestParam(required = false) ReviewState reviewState,
        @RequestParam(required = false) String search,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size,
        @CurrentUser User currentUser
    ) {
        LogFilter filter = new LogFilter(authorId, activityType, outcome, reviewState, search);
        Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));
        Page<LogSummary> result = logService.list(engagementId, currentUser, filter, pageable);

        return ResponseEntity.ok(Map.of(
            "items", result.getContent(),
            "page", result.getNumber(),
            "size", result.getSize(),
            "totalElements", result.getTotalElements(),
            "totalPages", result.getTotalPages()
        ));
    }

    @GetMapping("/api/logs/{logId}")
    public ResponseEntity<LogDetail> get(
        @PathVariable UUID logId,
        @CurrentUser User currentUser
    ) {
        return ResponseEntity.ok(logService.findDetailByIdAndAssertMember(logId, currentUser));
    }

    @GetMapping("/api/logs/{logId}/history")
    public ResponseEntity<java.util.List<LogVersionSummary>> history(
        @PathVariable UUID logId,
        @CurrentUser User currentUser
    ) {
        return ResponseEntity.ok(logService.historyFor(logId, currentUser));
    }

    @PutMapping("/api/logs/{logId}")
    public ResponseEntity<LogDetail> update(
        @PathVariable UUID logId,
        @Valid @RequestBody LogUpdateRequest request,
        @CurrentUser User currentUser
    ) {
        return ResponseEntity.ok(logService.update(logId, request, currentUser));
    }

    @PostMapping("/api/logs/{logId}/transition")
    public ResponseEntity<LogDetail> transition(
        @PathVariable UUID logId,
        @Valid @RequestBody TransitionRequest request,
        @CurrentUser User currentUser
    ) {
        return ResponseEntity.ok(logReviewService.transition(logId, request, currentUser));
    }
}
