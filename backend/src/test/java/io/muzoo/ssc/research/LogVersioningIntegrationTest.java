package io.muzoo.ssc.research;

import com.jayway.jsonpath.JsonPath;
import io.muzoo.ssc.research.domain.Engagement;
import io.muzoo.ssc.research.domain.EngagementRole;
import io.muzoo.ssc.research.domain.LogEntry;
import io.muzoo.ssc.research.domain.LogVersion;
import io.muzoo.ssc.research.domain.ReviewState;
import io.muzoo.ssc.research.domain.User;
import io.muzoo.ssc.research.support.IntegrationTestBase;
import io.muzoo.ssc.research.support.PostgresTestConfig;
import io.muzoo.ssc.research.service.LogService;
import io.muzoo.ssc.research.service.LogVersionService;
import io.muzoo.ssc.research.web.dto.LogUpdateRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Import(PostgresTestConfig.class)
class LogVersioningIntegrationTest extends IntegrationTestBase {

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private LogVersionService versionService;

    @Autowired
    private LogService logService;

    private static final String CREATE_BODY = """
        {
          "activityType": "RECONNAISSANCE",
          "title": "Test log",
          "description": "desc",
          "result": "result",
          "target": "10.0.0.1",
          "outcome": "IN_PROGRESS"
        }
        """;

    private String createLogViaApi(Engagement engagement, User author) throws Exception {
        String response = mockMvc.perform(post("/api/engagements/" + engagement.getId() + "/logs")
                .with(asUser(author))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(CREATE_BODY))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
        return response.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");
    }

    @Test
    void authorCanCreateAndEditDraftWithStableIdentityAndOrderedSnapshots() throws Exception {
        User leader = createUser("leader@test.local");
        User author = createUser("author@test.local");
        Engagement engagement = createEngagement(leader);
        addMember(engagement, author, EngagementRole.MEMBER);

        String response = mockMvc.perform(post("/api/engagements/" + engagement.getId() + "/logs")
                .with(asUser(author))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "activityType":"MANUAL_TESTING",
                      "title":"Inventory note",
                      "description":"**Initial observation**",
                      "result":"Initial result",
                      "target":"fixture.example",
                      "outcome":"IN_PROGRESS",
                      "tags":["initial","inventory"]
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.reviewState").value("DRAFT"))
            .andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(JsonPath.<String>read(response, "$.id"));

        mockMvc.perform(put(logUri(id))
                .with(asUser(author))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "title":"Updated inventory note",
                      "description":"**Updated observation**",
                      "tags":["reviewed"]
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(id.toString()));

        mockMvc.perform(get(logUri(id)).with(asUser(author)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(id.toString()))
            .andExpect(jsonPath("$.authorId").value(author.getId().intValue()))
            .andExpect(jsonPath("$.lastEditedById").value(author.getId().intValue()))
            .andExpect(jsonPath("$.engagementId").value(engagement.getId().intValue()))
            .andExpect(jsonPath("$.title").value("Updated inventory note"))
            .andExpect(jsonPath("$.activityType").value("MANUAL_TESTING"))
            .andExpect(jsonPath("$.description").value("**Updated observation**"))
            .andExpect(jsonPath("$.result").value("Initial result"))
            .andExpect(jsonPath("$.target").value("fixture.example"))
            .andExpect(jsonPath("$.outcome").value("IN_PROGRESS"))
            .andExpect(jsonPath("$.tags.length()").value(1))
            .andExpect(jsonPath("$.tags[0]").value("reviewed"))
            .andExpect(jsonPath("$.reviewState").value("DRAFT"));

        mockMvc.perform(get(logUri(id) + "/history").with(asUser(author)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].versionNumber").value(1))
            .andExpect(jsonPath("$[0].editedById").value(author.getId().intValue()))
            .andExpect(jsonPath("$[0].snapshot.title").value("Inventory note"))
            .andExpect(jsonPath("$[0].snapshot.description").value("**Initial observation**"))
            .andExpect(jsonPath("$[0].snapshot.tags[0]").value("initial"))
            .andExpect(jsonPath("$[1].versionNumber").value(2))
            .andExpect(jsonPath("$[1].editedById").value(author.getId().intValue()))
            .andExpect(jsonPath("$[1].snapshot.title").value("Updated inventory note"))
            .andExpect(jsonPath("$[1].snapshot.description").value("**Updated observation**"))
            .andExpect(jsonPath("$[1].snapshot.tags[0]").value("reviewed"));
    }

    @Test
    void invalidActivityAndDeniedEditsLeaveContentAndHistoryIntact() throws Exception {
        User leader = createUser("leader@test.local");
        User author = createUser("author@test.local");
        User other = createUser("other@test.local");
        Engagement engagement = createEngagement(leader);
        addMember(engagement, author, EngagementRole.MEMBER);
        addMember(engagement, other, EngagementRole.MEMBER);

        mockMvc.perform(post("/api/engagements/" + engagement.getId() + "/logs")
                .with(asUser(author))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(CREATE_BODY.replace("RECONNAISSANCE", "INVALID_ACTIVITY")))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value("Malformed request body"));
        assertEquals(0, logRepository.count());
        assertEquals(0, versionRepository.count());
        assertEquals(0, auditLogRepository.count());

        UUID id = UUID.fromString(createLogViaApi(engagement, author));
        LogEntry draft = logRepository.findById(id).orElseThrow();
        String edit = """
            {"title":"Changed title"}
            """;

        mockMvc.perform(put(logUri(id)).with(asUser(other)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(edit))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value("You can only edit your own logs"));
        LogEntry afterDeniedDraftEdit = logRepository.findById(id).orElseThrow();
        assertEquals(ReviewState.DRAFT, afterDeniedDraftEdit.getReviewState());
        assertEquals("Test log", afterDeniedDraftEdit.getTitle());
        assertEquals(draft.getVersion(), afterDeniedDraftEdit.getVersion());
        assertEquals(1, versionRepository.count());
        assertEquals(0, auditLogRepository.count());

        mockMvc.perform(post(logUri(id) + "/transition").with(asUser(author)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("""
                    {"action":"SUBMIT"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.reviewState").value("SUBMITTED"));
        LogEntry submitted = logRepository.findById(id).orElseThrow();

        mockMvc.perform(put(logUri(id)).with(asUser(author)).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(edit))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.message").value("Only draft logs can be edited"));
        LogEntry afterDeniedSubmittedEdit = logRepository.findById(id).orElseThrow();
        assertEquals(ReviewState.SUBMITTED, afterDeniedSubmittedEdit.getReviewState());
        assertEquals("Test log", afterDeniedSubmittedEdit.getTitle());
        assertEquals(submitted.getVersion(), afterDeniedSubmittedEdit.getVersion());
        assertEquals(author.getId(), afterDeniedSubmittedEdit.getLastEditedById());
        List<LogVersion> versions = versionRepository.findByLogOrderByVersionNumberAsc(afterDeniedSubmittedEdit);
        assertEquals(1, versions.size());
        assertEquals("Test log", versions.getFirst().getSnapshot().get("title"));
        assertEquals(1, auditLogRepository.count());
        assertEquals("SUBMIT", auditLogRepository.findAll().getFirst().getAction());
    }

    @Test
    void createProducesVersion1() throws Exception {
        User leader = createUser("leader@test.local");
        Engagement engagement = createEngagement(leader);
        String logId = createLogViaApi(engagement, leader);

        mockMvc.perform(get("/api/logs/" + logId + "/history").with(asUser(leader)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].versionNumber").value(1))
            .andExpect(jsonPath("$[0].snapshot.title").value("Test log"));
    }

    @Test
    void editProducesVersion2() throws Exception {
        User leader = createUser("leader@test.local");
        Engagement engagement = createEngagement(leader);
        String logId = createLogViaApi(engagement, leader);

        mockMvc.perform(put("/api/logs/" + logId)
                .with(asUser(leader))
                .with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"title":"edited title"}
                    """))
            .andExpect(status().isOk());

        mockMvc.perform(get("/api/logs/" + logId + "/history").with(asUser(leader)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].versionNumber").value(1))
            .andExpect(jsonPath("$[0].snapshot.title").value("Test log"))
            .andExpect(jsonPath("$[1].versionNumber").value(2))
            .andExpect(jsonPath("$[1].snapshot.title").value("edited title"));
    }

    @Test
    void multipleEditsProduceIncrementingVersions() throws Exception {
        User leader = createUser("leader@test.local");
        Engagement engagement = createEngagement(leader);
        String logId = createLogViaApi(engagement, leader);

        for (int i = 0; i < 3; i++) {
            mockMvc.perform(put("/api/logs/" + logId)
                    .with(asUser(leader))
                    .with(csrf())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"title\":\"edit " + i + "\"}"))
                .andExpect(status().isOk());
        }

        mockMvc.perform(get("/api/logs/" + logId + "/history").with(asUser(leader)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(4))
            .andExpect(jsonPath("$[3].versionNumber").value(4))
            .andExpect(jsonPath("$[3].snapshot.title").value("edit 2"));
    }

    @Test
    void memberCanViewHistory() throws Exception {
        User leader = createUser("leader@test.local");
        User member = createUser("member@test.local");
        Engagement engagement = createEngagement(leader);
        addMember(engagement, member, EngagementRole.MEMBER);
        String logId = createLogViaApi(engagement, leader);

        mockMvc.perform(get("/api/logs/" + logId + "/history").with(asUser(member)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void nonMemberCannotViewHistory() throws Exception {
        User leader = createUser("leader@test.local");
        User outsider = createUser("outsider@test.local");
        Engagement engagement = createEngagement(leader);
        LogEntry log = createLog(engagement, leader, ReviewState.DRAFT);

        mockMvc.perform(get("/api/logs/" + log.getId() + "/history").with(asUser(outsider)))
            .andExpect(status().isNotFound());
    }
    @Test
    void duplicateVersionNumbersAreRejectedByDatabase() throws Exception {
        User leader = createUser("leader@test.local");
        Engagement engagement = createEngagement(leader);
        UUID logId = UUID.fromString(createLogViaApi(engagement, leader));
        LogEntry log = logRepository.findById(logId).orElseThrow();

        assertThrows(DataIntegrityViolationException.class, () ->
            transactionTemplate.executeWithoutResult(status ->
                versionRepository.saveAndFlush(LogVersion.builder()
                    .log(log)
                    .versionNumber(1)
                    .snapshot(Map.of("title", "duplicate"))
                    .editedById(leader.getId())
                    .build())
            ));

        assertEquals(1, versionRepository.findByLogOrderByVersionNumberAsc(log).size());
    }

    @Test
    void concurrentSnapshotsGetUniqueSequentialNumbers() throws Exception {
        User leader = createUser("leader@test.local");
        Engagement engagement = createEngagement(leader);
        UUID logId = UUID.fromString(createLogViaApi(engagement, leader));
        CountDownLatch loaded = new CountDownLatch(2);
        CountDownLatch proceed = new CountDownLatch(1);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            List<Future<?>> results = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                results.add(executor.submit(() ->
                    transactionTemplate.executeWithoutResult(status -> {
                        LogEntry log = logRepository.findById(logId).orElseThrow();
                        loaded.countDown();
                        await(proceed);
                        versionService.snapshot(log, leader.getId());
                    })
                ));
            }

            assertTrue(loaded.await(10, TimeUnit.SECONDS));
            proceed.countDown();
            for (Future<?> result : results) {
                result.get(20, TimeUnit.SECONDS);
            }
        } finally {
            proceed.countDown();
            executor.shutdownNow();
        }

        LogEntry log = logRepository.findById(logId).orElseThrow();
        List<Integer> versions = versionRepository.findByLogOrderByVersionNumberAsc(log).stream()
            .map(LogVersion::getVersionNumber)
            .toList();
        assertEquals(List.of(1, 2, 3), versions);
    }

    @Test
    void concurrentEditsOnlySnapshotCommittedChanges() throws Exception {
        User leader = createUser("leader@test.local");
        Engagement engagement = createEngagement(leader);
        UUID logId = UUID.fromString(createLogViaApi(engagement, leader));
        CountDownLatch loaded = new CountDownLatch(2);
        CountDownLatch proceed = new CountDownLatch(1);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            List<Future<Throwable>> results = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                String title = "Concurrent edit " + i;
                results.add(executor.submit(() -> {
                    try {
                        transactionTemplate.executeWithoutResult(status -> {
                            logRepository.findById(logId).orElseThrow();
                            loaded.countDown();
                            await(proceed);
                            logService.update(logId, new LogUpdateRequest(
                                null, title, null, null, null, null, null, null, null, null
                            ), leader);
                        });
                        return null;
                    } catch (Throwable ex) {
                        return ex;
                    }
                }));
            }

            assertTrue(loaded.await(10, TimeUnit.SECONDS));
            proceed.countDown();

            List<Throwable> failures = new ArrayList<>();
            for (Future<Throwable> result : results) {
                Throwable failure = result.get(20, TimeUnit.SECONDS);
                if (failure != null) {
                    failures.add(failure);
                }
            }
            assertEquals(1, failures.size());
            assertInstanceOf(OptimisticLockingFailureException.class, failures.get(0));
        } finally {
            proceed.countDown();
            executor.shutdownNow();
        }

        LogEntry log = logRepository.findById(logId).orElseThrow();
        List<LogVersion> versions = versionRepository.findByLogOrderByVersionNumberAsc(log);
        assertEquals(List.of(1, 2), versions.stream().map(LogVersion::getVersionNumber).toList());
        assertEquals(log.getTitle(), versions.get(1).getSnapshot().get("title"));
    }

    private void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ex);
        }
    }

}
