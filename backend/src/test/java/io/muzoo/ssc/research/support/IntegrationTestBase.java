package io.muzoo.ssc.research.support;

import io.muzoo.ssc.research.domain.ActivityType;
import io.muzoo.ssc.research.domain.Engagement;
import io.muzoo.ssc.research.domain.EngagementMember;
import io.muzoo.ssc.research.domain.EngagementRole;
import io.muzoo.ssc.research.domain.EngagementStatus;
import io.muzoo.ssc.research.domain.LogEntry;
import io.muzoo.ssc.research.domain.Outcome;
import io.muzoo.ssc.research.domain.ReviewState;
import io.muzoo.ssc.research.domain.User;
import io.muzoo.ssc.research.repository.AuditLogRepository;
import io.muzoo.ssc.research.repository.EngagementMemberRepository;
import io.muzoo.ssc.research.repository.EngagementRepository;
import io.muzoo.ssc.research.repository.JoinCodeRepository;
import io.muzoo.ssc.research.repository.LogEntryRepository;
import io.muzoo.ssc.research.repository.LogVersionRepository;
import io.muzoo.ssc.research.repository.UserRepository;
import io.muzoo.ssc.research.security.AuthenticatedUser;
import io.muzoo.ssc.research.security.ResearchUserDetailsService;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

@SpringBootTest
@AutoConfigureMockMvc
public abstract class IntegrationTestBase {

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected UserRepository userRepository;

    @Autowired
    protected EngagementRepository engagementRepository;

    @Autowired
    protected EngagementMemberRepository memberRepository;

    @Autowired
    protected JoinCodeRepository joinCodeRepository;

    @Autowired
    protected LogEntryRepository logRepository;

    @Autowired
    protected LogVersionRepository versionRepository;

    @Autowired
    protected AuditLogRepository auditLogRepository;

    @Autowired
    protected PasswordEncoder passwordEncoder;

    @Autowired
    protected ResearchUserDetailsService userDetailsService;

    @BeforeEach
    void wipeData() {
        versionRepository.deleteAll();
        auditLogRepository.deleteAll();
        logRepository.deleteAll();
        memberRepository.deleteAll();
        joinCodeRepository.deleteAll();
        engagementRepository.deleteAll();
        userRepository.deleteAll();
    }

    protected User createUser(String email) {
        User user = User.builder()
            .email(email)
            .passwordHash(passwordEncoder.encode("password"))
            .displayName(email)
            .build();
        return userRepository.save(user);
    }

    protected Engagement createEngagement(User leader) {
        Engagement engagement = Engagement.builder()
            .name("Test Engagement")
            .description("test description")
            .status(EngagementStatus.ACTIVE)
            .leader(leader)
            .build();
        engagement = engagementRepository.save(engagement);
        addMember(engagement, leader, EngagementRole.LEADER);
        return engagement;
    }

    protected EngagementMember addMember(Engagement engagement, User user, EngagementRole role) {
        EngagementMember member = EngagementMember.builder()
            .engagement(engagement)
            .user(user)
            .role(role)
            .joinedVia("test")
            .build();
        return memberRepository.save(member);
    }

    protected LogEntry createLog(Engagement engagement, User author, ReviewState state) {
        LogEntry log = LogEntry.builder()
            .engagement(engagement)
            .author(author)
            .activityType(ActivityType.RECONNAISSANCE)
            .title("Test log")
            .description("desc")
            .result("result")
            .target("10.0.0.1")
            .outcome(Outcome.IN_PROGRESS)
            .reviewState(state)
            .lastEditedById(author.getId())
            .build();
        return logRepository.save(log);
    }

    protected AuthenticatedUser principalFor(User user) {
        return (AuthenticatedUser) userDetailsService.loadUserByUsername(user.getEmail());
    }

    protected org.springframework.test.web.servlet.request.RequestPostProcessor asUser(User user) {
        return org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user(principalFor(user));
    }

    protected String logUri(UUID id) {
        return "/api/logs/" + id;
    }
}
