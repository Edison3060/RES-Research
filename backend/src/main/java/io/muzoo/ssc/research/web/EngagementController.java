package io.muzoo.ssc.research.web;

import io.muzoo.ssc.research.domain.Engagement;
import io.muzoo.ssc.research.domain.User;
import io.muzoo.ssc.research.security.CurrentUser;
import io.muzoo.ssc.research.service.EngagementService;
import io.muzoo.ssc.research.service.MembershipService;
import io.muzoo.ssc.research.web.dto.AuditLogEntry;
import io.muzoo.ssc.research.web.dto.CreateEngagementRequest;
import io.muzoo.ssc.research.web.dto.EngagementDetail;
import io.muzoo.ssc.research.web.dto.EngagementSummary;
import io.muzoo.ssc.research.web.dto.ExportRequest;
import io.muzoo.ssc.research.web.dto.TransferLeadershipRequest;
import io.muzoo.ssc.research.web.dto.UpdateEngagementRequest;
import jakarta.validation.Valid;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/engagements")
public class EngagementController {

    private final EngagementService engagementService;
    private final MembershipService membershipService;
    private final io.muzoo.ssc.research.service.ExportService exportService;

    public EngagementController(
        EngagementService engagementService,
        MembershipService membershipService,
        io.muzoo.ssc.research.service.ExportService exportService
    ) {
        this.engagementService = engagementService;
        this.membershipService = membershipService;
        this.exportService = exportService;
    }

    @GetMapping
    public ResponseEntity<List<EngagementSummary>> listMine(@CurrentUser User currentUser) {
        return ResponseEntity.ok(engagementService.listSummariesForUser(currentUser));
    }

    @PostMapping
    public ResponseEntity<EngagementSummary> create(
        @Valid @RequestBody CreateEngagementRequest request,
        @CurrentUser User currentUser
    ) {
        Engagement engagement = engagementService.create(request, currentUser);
        return ResponseEntity.ok(
            EngagementSummary.from(engagement, "LEADER")
        );
    }

    @GetMapping("/{id}")
    public ResponseEntity<EngagementDetail> get(
        @PathVariable Long id,
        @CurrentUser User currentUser
    ) {
        return ResponseEntity.ok(engagementService.getDetailForMember(id, currentUser));
    }

    @GetMapping("/{id}/audit")
    public ResponseEntity<List<AuditLogEntry>> audit(
        @PathVariable Long id,
        @CurrentUser User currentUser
    ) {
        return ResponseEntity.ok(engagementService.getAuditLogForLeader(id, currentUser));
    }

    @PostMapping("/{id}/export")
    public ResponseEntity<ByteArrayResource> export(
        @PathVariable Long id,
        @Valid @RequestBody ExportRequest request,
        @CurrentUser User currentUser
    ) {
        io.muzoo.ssc.research.service.export.ReportOutput output = exportService.export(id, request, currentUser);

        ContentDisposition disposition = ContentDisposition.attachment()
            .filename(output.filename())
            .build();

        HttpHeaders headers = new HttpHeaders();
        headers.setContentDisposition(disposition);
        headers.setContentType(MediaType.parseMediaType(output.contentType()));

        ByteArrayResource resource = new ByteArrayResource(output.content());
        return ResponseEntity.ok()
            .headers(headers)
            .contentLength(output.content().length)
            .body(resource);
    }

    @PutMapping("/{id}")
    public ResponseEntity<EngagementDetail> update(
        @PathVariable Long id,
        @Valid @RequestBody UpdateEngagementRequest request,
        @CurrentUser User currentUser
    ) {
        return ResponseEntity.ok(engagementService.updateAndBuildDetail(id, currentUser, request));
    }

    @DeleteMapping("/{id}/members/{userId}")
    public ResponseEntity<Void> removeMember(
        @PathVariable Long id,
        @PathVariable Long userId,
        @CurrentUser User currentUser
    ) {
        Engagement engagement = engagementService.findByIdAndAssertLeader(id, currentUser);
        membershipService.removeMember(engagement, userId, currentUser);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/transfer-leadership")
    public ResponseEntity<Void> transferLeadership(
        @PathVariable Long id,
        @Valid @RequestBody TransferLeadershipRequest request,
        @CurrentUser User currentUser
    ) {
        Engagement engagement = engagementService.findByIdAndAssertLeader(id, currentUser);
        membershipService.transferLeadership(engagement, currentUser, request.newLeaderId());
        return ResponseEntity.noContent().build();
    }
}
