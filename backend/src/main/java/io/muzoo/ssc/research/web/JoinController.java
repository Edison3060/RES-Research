package io.muzoo.ssc.research.web;

import io.muzoo.ssc.research.domain.Engagement;
import io.muzoo.ssc.research.domain.User;
import io.muzoo.ssc.research.security.CurrentUser;
import io.muzoo.ssc.research.service.EngagementService;
import io.muzoo.ssc.research.service.JoinCodeService;
import io.muzoo.ssc.research.service.MembershipService;
import io.muzoo.ssc.research.web.dto.EngagementSummary;
import io.muzoo.ssc.research.web.dto.JoinCodeResponse;
import io.muzoo.ssc.research.web.dto.JoinRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class JoinController {

    private final JoinCodeService joinCodeService;
    private final MembershipService membershipService;
    private final EngagementService engagementService;

    public JoinController(
        JoinCodeService joinCodeService,
        MembershipService membershipService,
        EngagementService engagementService
    ) {
        this.joinCodeService = joinCodeService;
        this.membershipService = membershipService;
        this.engagementService = engagementService;
    }

    @PostMapping("/join")
    public ResponseEntity<EngagementSummary> join(
        @Valid @RequestBody JoinRequest request,
        @CurrentUser User currentUser
    ) {
        return ResponseEntity.ok(engagementService.joinByCode(request.code(), currentUser));
    }

    @PostMapping("/engagements/{id}/join-code")
    public ResponseEntity<JoinCodeResponse> generateJoinCode(
        @PathVariable Long id,
        @CurrentUser User currentUser
    ) {
        Engagement engagement = engagementService.findByIdAndAssertMember(id, currentUser);
        membershipService.assertLeader(engagement, currentUser);

        String code = joinCodeService.generateFor(engagement, currentUser);

        return ResponseEntity.ok(new JoinCodeResponse(code, engagement.getId()));
    }
}
