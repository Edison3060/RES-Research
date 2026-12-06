package io.muzoo.ssc.research;

import io.muzoo.ssc.research.domain.AuditLog;
import io.muzoo.ssc.research.domain.Engagement;
import io.muzoo.ssc.research.domain.EngagementRole;
import io.muzoo.ssc.research.domain.LogEntry;
import io.muzoo.ssc.research.domain.ReviewAction;
import io.muzoo.ssc.research.domain.ReviewState;
import io.muzoo.ssc.research.domain.User;
import io.muzoo.ssc.research.service.LogReviewService;
import io.muzoo.ssc.research.service.MembershipService;
import io.muzoo.ssc.research.support.IntegrationTestBase;
import io.muzoo.ssc.research.support.PostgresTestConfig;
import io.muzoo.ssc.research.web.dto.TransitionRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.web.servlet.MvcResult;

import java.sql.SQLException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Import(PostgresTestConfig.class)
class AuditLogIntegrationTest extends IntegrationTestBase {

    @Autowired
    private MembershipService membershipService;

    @Autowired
    private LogReviewService logReviewService;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private JdbcTemplate jdbc;

    private List<AuditLog> auditFor(Engagement engagement) {
        return auditLogRepository.findByEngagementId(String.valueOf(engagement.getId()), 200);
    }

    @Test
    void submitCreatesAuditEntry() throws Exception {
        User leader = createUser("leader@test.local");
        User author = createUser("author@test.local");
        Engagement engagement = createEngagement(leader);
        addMember(engagement, author, EngagementRole.MEMBER);
        LogEntry log = createLog(engagement, author, ReviewState.DRAFT);

        mockMvc.perform(post("/api/logs/" + log.getId() + "/transition")
                .with(asUser(author))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"action":"SUBMIT"}
                    """))
            .andExpect(status().isOk());

        mockMvc.perform(get("/api/engagements/" + engagement.getId() + "/audit").with(asUser(leader)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].action").value("SUBMIT"))
            .andExpect(jsonPath("$[0].targetType").value("LOG"))
            .andExpect(jsonPath("$[0].metadata.fromState").value("DRAFT"))
            .andExpect(jsonPath("$[0].metadata.toState").value("SUBMITTED"));
    }

    @Test
    void approveCreatesAuditEntry() throws Exception {
        User leader = createUser("leader@test.local");
        Engagement engagement = createEngagement(leader);
        LogEntry log = createLog(engagement, leader, ReviewState.SUBMITTED);

        mockMvc.perform(post("/api/logs/" + log.getId() + "/transition")
                .with(asUser(leader))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"action":"APPROVE"}
                    """))
            .andExpect(status().isOk());

        mockMvc.perform(get("/api/engagements/" + engagement.getId() + "/audit").with(asUser(leader)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].action").value("APPROVE"))
            .andExpect(jsonPath("$[0].metadata.fromState").value("SUBMITTED"))
            .andExpect(jsonPath("$[0].metadata.toState").value("APPROVED"));
    }

    @Test
    void rejectCreatesAuditEntryWithComment() throws Exception {
        User leader = createUser("leader@test.local");
        User author = createUser("author@test.local");
        Engagement engagement = createEngagement(leader);
        addMember(engagement, author, EngagementRole.MEMBER);
        LogEntry log = createLog(engagement, author, ReviewState.SUBMITTED);

        mockMvc.perform(post("/api/logs/" + log.getId() + "/transition")
                .with(asUser(leader))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"action":"REJECT","comment":"fix the title"}
                    """))
            .andExpect(status().isOk());

        mockMvc.perform(get("/api/engagements/" + engagement.getId() + "/audit").with(asUser(leader)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].action").value("REJECT"))
            .andExpect(jsonPath("$[0].metadata.fromState").value("SUBMITTED"))
            .andExpect(jsonPath("$[0].metadata.toState").value("DRAFT"))
            .andExpect(jsonPath("$[0].metadata.comment").value("fix the title"));
    }

    @Test
    void multipleTransitionsProduceOrderedAuditTrail() throws Exception {
        User leader = createUser("leader@test.local");
        User author = createUser("author@test.local");
        Engagement engagement = createEngagement(leader);
        addMember(engagement, author, EngagementRole.MEMBER);
        LogEntry log = createLog(engagement, author, ReviewState.DRAFT);

        mockMvc.perform(post("/api/logs/" + log.getId() + "/transition")
                .with(asUser(author)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"action":"SUBMIT"}
                    """))
            .andExpect(status().isOk());

        mockMvc.perform(post("/api/logs/" + log.getId() + "/transition")
                .with(asUser(leader)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"action":"REJECT","comment":"no"}
                    """))
            .andExpect(status().isOk());

        mockMvc.perform(post("/api/logs/" + log.getId() + "/transition")
                .with(asUser(author)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"action":"SUBMIT"}
                    """))
            .andExpect(status().isOk());

        mockMvc.perform(get("/api/engagements/" + engagement.getId() + "/audit").with(asUser(leader)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(3));
    }

    @Test
    void memberCannotViewAuditLog() throws Exception {
        User leader = createUser("leader@test.local");
        User member = createUser("member@test.local");
        Engagement engagement = createEngagement(leader);
        addMember(engagement, member, EngagementRole.MEMBER);

        mockMvc.perform(get("/api/engagements/" + engagement.getId() + "/audit").with(asUser(member)))
            .andExpect(status().isForbidden());
    }

    @Test
    void auditEntriesScopedToEngagement() throws Exception {
        User leader = createUser("leader@test.local");
        Engagement eng1 = createEngagement(leader);
        Engagement eng2 = createEngagement(leader);
        LogEntry log1 = createLog(eng1, leader, ReviewState.DRAFT);
        LogEntry log2 = createLog(eng2, leader, ReviewState.DRAFT);

        mockMvc.perform(post("/api/logs/" + log1.getId() + "/transition")
                .with(asUser(leader)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"action":"SUBMIT"}
                    """))
            .andExpect(status().isOk());

        mockMvc.perform(get("/api/engagements/" + eng1.getId() + "/audit").with(asUser(leader)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1));

        mockMvc.perform(get("/api/engagements/" + eng2.getId() + "/audit").with(asUser(leader)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(0));
    }
    @Test
    void reExportCreatesLogAndEngagementAuditEntries() throws Exception {
        User leader = createUser("leader@test.local");
        Engagement engagement = createEngagement(leader);
        LogEntry log = createLog(engagement, leader, ReviewState.EXPORTED);

        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/engagements/" + engagement.getId() + "/export")
                    .with(asUser(leader))
                    .with(csrf())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                        {"format":"CSV","includeExported":true}
                        """))
                .andExpect(status().isOk());
        }

        List<AuditLog> entries = auditFor(engagement);
        assertEquals(4, entries.size());
        assertEquals(2, entries.stream().filter(e -> e.getAction().equals("EXPORT_ENGAGEMENT")).count());
        List<AuditLog> logExports = entries.stream().filter(e -> e.getAction().equals("EXPORT")).toList();
        assertEquals(2, logExports.size());
        for (AuditLog entry : logExports) {
            assertEquals(log.getId().toString(), entry.getTargetId());
            assertEquals("EXPORTED", entry.getMetadata().get("fromState"));
            assertEquals("EXPORTED", entry.getMetadata().get("toState"));
        }
        for (AuditLog entry : entries.stream().filter(e -> e.getAction().equals("EXPORT_ENGAGEMENT")).toList()) {
            assertEquals("CSV", entry.getMetadata().get("format"));
            assertEquals(1, entry.getMetadata().get("logCount"));
            assertEquals(true, entry.getMetadata().get("includeExported"));
        }
    }

    @Test
    void emptyExportStillCreatesAuditEntry() throws Exception {
        User leader = createUser("leader@test.local");
        Engagement engagement = createEngagement(leader);

        mockMvc.perform(post("/api/engagements/" + engagement.getId() + "/export")
                .with(asUser(leader))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"format":"CSV"}
                    """))
            .andExpect(status().isOk());

        List<AuditLog> entries = auditFor(engagement);
        assertEquals(1, entries.size());
        assertEquals("EXPORT_ENGAGEMENT", entries.get(0).getAction());
        assertEquals(0, entries.get(0).getMetadata().get("logCount"));
    }

    @Test
    void memberRemovalCreatesAuditEntry() throws Exception {
        User leader = createUser("leader@test.local");
        User member = createUser("member@test.local");
        Engagement engagement = createEngagement(leader);
        addMember(engagement, member, EngagementRole.MEMBER);

        mockMvc.perform(delete("/api/engagements/" + engagement.getId() + "/members/" + member.getId())
                .with(asUser(leader))
                .with(csrf()))
            .andExpect(status().isNoContent());

        List<AuditLog> entries = auditFor(engagement);
        assertEquals(1, entries.size());
        assertEquals("REMOVE_MEMBER", entries.get(0).getAction());
        assertEquals("MEMBER", entries.get(0).getTargetType());
        assertEquals(member.getId().toString(), entries.get(0).getTargetId());
        assertEquals(leader.getId(), entries.get(0).getActorId());
    }

    @Test
    void leadershipTransferCreatesAuditEntry() throws Exception {
        User leader = createUser("leader@test.local");
        User member = createUser("member@test.local");
        Engagement engagement = createEngagement(leader);
        addMember(engagement, member, EngagementRole.MEMBER);

        mockMvc.perform(post("/api/engagements/" + engagement.getId() + "/transfer-leadership")
                .with(asUser(leader))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"newLeaderId\":" + member.getId() + "}"))
            .andExpect(status().isNoContent());

        List<AuditLog> entries = auditFor(engagement);
        assertEquals(1, entries.size());
        assertEquals("TRANSFER_LEADERSHIP", entries.get(0).getAction());
        assertEquals(leader.getId().longValue(), ((Number) entries.get(0).getMetadata().get("previousLeaderId")).longValue());
        assertEquals(member.getId().longValue(), ((Number) entries.get(0).getMetadata().get("newLeaderId")).longValue());

        mockMvc.perform(get("/api/engagements/" + engagement.getId() + "/audit")
                .with(asUser(member)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].action").value("TRANSFER_LEADERSHIP"));
    }

    @Test
    void generatingAndRegeneratingJoinCodeCreatesAuditEntries() throws Exception {
        User leader = createUser("leader@test.local");
        Engagement engagement = createEngagement(leader);

        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/engagements/" + engagement.getId() + "/join-code")
                    .with(asUser(leader))
                    .with(csrf()))
                .andExpect(status().isOk());
        }

        List<AuditLog> entries = auditFor(engagement);
        assertEquals(2, entries.size());
        assertTrue(entries.stream().anyMatch(e -> e.getAction().equals("GENERATE_JOIN_CODE")
            && Boolean.FALSE.equals(e.getMetadata().get("regenerated"))));
        assertTrue(entries.stream().anyMatch(e -> e.getAction().equals("REGENERATE_JOIN_CODE")
            && Boolean.TRUE.equals(e.getMetadata().get("regenerated"))));
        assertFalse(entries.stream().anyMatch(e -> e.getMetadata().containsKey("code")));
    }

    @Test
    void joiningEngagementCreatesAuditEntry() throws Exception {
        User leader = createUser("leader@test.local");
        User member = createUser("member@test.local");
        Engagement engagement = createEngagement(leader);

        String code = mockMvc.perform(post("/api/engagements/" + engagement.getId() + "/join-code")
                .with(asUser(leader)).with(csrf()))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString()
            .replaceAll(".*\"code\":\"([^\"]+)\".*", "$1");

        mockMvc.perform(post("/api/join")
                .with(asUser(member))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"" + code + "\"}"))
            .andExpect(status().isOk());

        AuditLog entry = auditFor(engagement).stream()
            .filter(e -> e.getAction().equals("JOIN_ENGAGEMENT"))
            .findFirst().orElseThrow();
        assertEquals(member.getId(), entry.getActorId());
        assertEquals(member.getId().toString(), entry.getTargetId());
        assertEquals(false, entry.getMetadata().get("rejoined"));
    }

    @Test
    void scopeChangesAreAuditedWithoutStoringSensitiveValues() throws Exception {
        User leader = createUser("leader@test.local");
        Engagement engagement = createEngagement(leader);

        mockMvc.perform(put("/api/engagements/" + engagement.getId())
                .with(asUser(leader))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"allowedHours":"09:00-17:00","inScopeTargets":["10.0.0.1"]}
                    """))
            .andExpect(status().isOk());

        List<AuditLog> entries = auditFor(engagement);
        assertEquals(1, entries.size());
        assertEquals("UPDATE_ENGAGEMENT", entries.get(0).getAction());
        List<?> fields = (List<?>) entries.get(0).getMetadata().get("changedFields");
        assertTrue(fields.contains("allowedHours"));
        assertTrue(fields.contains("inScopeTargets"));
        assertFalse(entries.get(0).getMetadata().toString().contains("10.0.0.1"));
    }

    @Test
    void failedLeadershipTransferDoesNotCreateAuditEntry() {
        User leader = createUser("leader@test.local");
        User member = createUser("member@test.local");
        Engagement engagement = createEngagement(leader);
        addMember(engagement, member, EngagementRole.MEMBER);

        Engagement stale = engagementRepository.findById(engagement.getId()).orElseThrow();
        Engagement updated = engagementRepository.findById(engagement.getId()).orElseThrow();
        updated.setDescription("Newer description");
        engagementRepository.saveAndFlush(updated);

        assertThrows(OptimisticLockingFailureException.class, () ->
            membershipService.transferLeadership(stale, leader, member.getId()));

        assertTrue(auditFor(engagement).isEmpty());
    }

    @Test
    void rolledBackApprovalLeavesSubmittedStateAndNoAudit() {
        User leader = createUser("leader@test.local");
        Engagement engagement = createEngagement(leader);
        LogEntry log = createLog(engagement, leader, ReviewState.SUBMITTED);

        transactionTemplate.executeWithoutResult(status -> {
            assertEquals(ReviewState.APPROVED, logReviewService.transition(
                log.getId(), new TransitionRequest(ReviewAction.APPROVE, null), leader
            ).reviewState());
            logRepository.flush();
            status.setRollbackOnly();
        });

        assertEquals(ReviewState.SUBMITTED, logRepository.findById(log.getId()).orElseThrow().getReviewState());
        assertTrue(auditFor(engagement).isEmpty());
    }
    @Test
    void rejectedAuditWriteRollsBackLeadershipTransfer() throws Exception {
        User leader = createUser("leader@test.local");
        User member = createUser("member@test.local");
        Engagement engagement = createEngagement(leader);
        addMember(engagement, member, EngagementRole.MEMBER);
        String transferUri = "/api/engagements/" + engagement.getId() + "/transfer-leadership";

        rejectAuditWrites();
        try {
            mockMvc.perform(post(transferUri).with(asUser(leader)).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"newLeaderId\":" + member.getId() + "}"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("Something went wrong"))
                .andExpect(this::assertAuditConstraintRejected);
        } finally {
            allowAuditWrites();
        }

        Engagement reloaded = engagementRepository.findById(engagement.getId()).orElseThrow();
        assertEquals(leader.getId(), jdbc.queryForObject(
            "SELECT leader_id FROM engagements WHERE id = ?", Long.class, engagement.getId()));
        assertEquals(engagement.getVersion(), reloaded.getVersion());
        assertEquals(EngagementRole.LEADER, memberRepository.findByEngagementAndUser(engagement, leader)
            .orElseThrow().getRole());
        assertEquals(EngagementRole.MEMBER, memberRepository.findByEngagementAndUser(engagement, member)
            .orElseThrow().getRole());
        assertEquals(0, auditLogRepository.count());
    }

    @Test
    void rejectedAuditWriteRollsBackReviewApproval() throws Exception {
        User leader = createUser("leader@test.local");
        Engagement engagement = createEngagement(leader);
        LogEntry log = createLog(engagement, leader, ReviewState.SUBMITTED);

        rejectAuditWrites();
        try {
            mockMvc.perform(post(logUri(log.getId()) + "/transition").with(asUser(leader)).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                        {"action":"APPROVE"}
                        """))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("Something went wrong"))
                .andExpect(this::assertAuditConstraintRejected);
        } finally {
            allowAuditWrites();
        }

        assertUnchangedReview(log);
        assertEquals(0, auditLogRepository.count());
    }

    @Test
    void rejectedAggregateAuditWriteRollsBackEveryExportedLogAndAudit() throws Exception {
        User leader = createUser("leader@test.local");
        Engagement engagement = createEngagement(leader);
        LogEntry first = createLog(engagement, leader, ReviewState.APPROVED);
        LogEntry second = createLog(engagement, leader, ReviewState.APPROVED);

        rejectAuditWrites();
        try {
            mockMvc.perform(post("/api/engagements/" + engagement.getId() + "/export")
                    .with(asUser(leader)).with(csrf())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                        {"format":"JSON"}
                        """))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("Something went wrong"))
                .andExpect(header().doesNotExist("Content-Disposition"))
                .andExpect(this::assertAuditConstraintRejected);
        } finally {
            allowAuditWrites();
        }

        assertUnchangedReview(first);
        assertUnchangedReview(second);
        assertEquals(0, auditLogRepository.count());
    }

    private void assertUnchangedReview(LogEntry original) {
        LogEntry reloaded = logRepository.findById(original.getId()).orElseThrow();
        assertEquals(original.getReviewState(), reloaded.getReviewState());
        assertEquals(original.getVersion(), reloaded.getVersion());
    }

    private void assertAuditConstraintRejected(MvcResult result) {
        Throwable cause = result.getResolvedException();
        while (cause != null && !(cause instanceof SQLException)) {
            cause = cause.getCause();
        }
        assertTrue(cause instanceof SQLException, "Expected the database to reject the audit write");
        assertEquals("23514", ((SQLException) cause).getSQLState());
        assertTrue(cause.getMessage().contains("test_reject_audit"));
    }

    private void rejectAuditWrites() {
        jdbc.execute("""
            ALTER TABLE audit_log ADD CONSTRAINT test_reject_audit
            CHECK (action NOT IN ('TRANSFER_LEADERSHIP', 'APPROVE', 'EXPORT_ENGAGEMENT'))
            """);
    }

    private void allowAuditWrites() {
        jdbc.execute("ALTER TABLE audit_log DROP CONSTRAINT test_reject_audit");
    }

}
