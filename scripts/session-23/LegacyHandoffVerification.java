import io.muzoo.ssc.rescore.ingest.LegacyResearchParser;
import io.muzoo.ssc.rescore.policy.AccessPolicy.Principal;
import io.muzoo.ssc.rescore.policy.AccessPolicy.Role;
import io.muzoo.ssc.rescore.repository.ImportRepository;
import io.muzoo.ssc.rescore.repository.ImportRepository.TrustedScope;
import io.muzoo.ssc.rescore.security.SessionMutationGate;
import io.muzoo.ssc.rescore.security.SessionRegistry;
import io.muzoo.ssc.rescore.security.TenantGuard;
import io.muzoo.ssc.rescore.service.ImportAuditService;
import io.muzoo.ssc.rescore.web.EvidenceController;
import io.muzoo.ssc.rescore.web.ImportController;
import io.muzoo.ssc.rescore.web.ImportController.ServerTarget;
import io.muzoo.ssc.rescore.web.exception.ApiErrorKind;
import io.muzoo.ssc.rescore.web.exception.ApiException;
import io.muzoo.ssc.research.service.export.EngagementReportData;
import io.muzoo.ssc.research.service.export.JsonReportStrategy;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;

public class LegacyHandoffVerification {
    static final UUID SOURCE = UUID.fromString("00000000-0000-4000-8000-000000000001");
    static final Instant CREATED = Instant.parse("2026-11-01T12:00:00Z");
    static final Instant EXPORTED = Instant.parse("2026-11-01T13:00:00Z");
    static final JsonMapper JSON = JsonMapper.builder().build();
    static final JsonReportStrategy PRODUCER = new JsonReportStrategy(JSON);
    static final String SCHEMA = "rescore_ci_00000000000000000000000000000023";

    static byte[] export(List<String> targets, List<String> tags, String title, boolean duplicate) {
        var image = new EngagementReportData.ImageAttachment("sample.png", "image/png", new byte[] {1, 2, 3});
        var log = new EngagementReportData.LogReportEntry(SOURCE.toString(), CREATED,
                "Synthetic Lead", "RECONNAISSANCE", title, "**Raw** Markdown",
                "<strong>Raw</strong> Markdown", "Observed *text*", "<em>text</em>",
                "example.invalid", null, "IN_PROGRESS", "APPROVED", tags, null, null, List.of(image));
        return PRODUCER.generate(new EngagementReportData(42L, "Synthetic Engagement",
                "Synthetic fixture", LocalDate.parse("2026-11-01"), null, "Synthetic Lead",
                List.of(new EngagementReportData.MemberInfo("lead@example.invalid", "Synthetic Lead", "LEADER")),
                targets, null, null, null, null, null, EXPORTED, 2,
                duplicate ? List.of(log, log) : List.of(log))).content();
    }

    static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    static void denied(String expected, Runnable action) {
        try { action.run(); }
        catch (IllegalArgumentException | SecurityException error) {
            require(expected.equals(error.getMessage()), "expected " + expected + ", received " + error.getMessage());
            return;
        }
        throw new AssertionError("expected " + expected);
    }

    record Actor(TrustedScope scope, String session, String csrf) {}

    static Actor seed(JdbcTemplate database, SessionRegistry sessions, SessionMutationGate gate,
                      Map<UUID, Principal> principals) {
        UUID org = UUID.randomUUID(), client = UUID.randomUUID(), engagement = UUID.randomUUID();
        database.update("INSERT INTO ci_organizations VALUES (?)", org);
        database.update("INSERT INTO ci_clients VALUES (?, ?)", org, client);
        database.update("INSERT INTO ci_engagements VALUES (?, ?, ?)", org, client, engagement);
        UUID actor = UUID.randomUUID();
        principals.put(actor, new Principal(org, Role.AUDITOR, Set.of(client), Set.of(engagement)));
        String token = sessions.issue(new SessionRegistry.Identity(actor, org)).token();
        return new Actor(new TrustedScope(org, client, engagement, "research-synthetic"), token, gate.csrfToken(token));
    }

    static ImportAuditService.UploadReceipt upload(ImportController controller, Actor actor, byte[] file) {
        return controller.upload(new ServerTarget(actor.scope(), 42), actor.session(), actor.csrf(),
                "legacy-evidence.json", "application/octet-stream", file.length, new ByteArrayInputStream(file));
    }

    static List<Long> counts(JdbcTemplate db) {
        return db.queryForList("""
                SELECT total FROM (VALUES
                    (1, (SELECT count(*) FROM ci_import_batches)),
                    (2, (SELECT count(*) FROM ci_source_logs)),
                    (3, (SELECT count(*) FROM ci_import_source_digests)),
                    (4, (SELECT count(*) FROM ci_import_batch_sources)),
                    (5, (SELECT count(*) FROM ci_import_attempts)),
                    (6, (SELECT count(*) FROM ci_findings)),
                    (7, (SELECT count(*) FROM ci_finding_source_links))
                ) counts(position, total) ORDER BY position
                """, Long.class);
    }

    public static void main(String[] args) throws Exception {
        byte[] normalizedUnset = export(null, null, "Synthetic activity", false);
        byte[] compatible = export(List.of("example.invalid"), List.of("synthetic"), "Synthetic activity", false);
        byte[] changed = export(List.of("example.invalid"), List.of("synthetic"), "Changed synthetic activity", false);
        Path fixtures = Path.of(args[1]);
        byte[] historicalNullable = Files.readAllBytes(fixtures.resolve("producer-nullable.json"));
        byte[] historicalNullTags = new String(historicalNullable, java.nio.charset.StandardCharsets.UTF_8)
                .replace("\"inScopeTargets\" : null", "\"inScopeTargets\" : [ \"example.invalid\" ]")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        String normalizedText = new String(normalizedUnset, java.nio.charset.StandardCharsets.UTF_8);
        require(normalizedText.contains("\"inScopeTargets\" : [ ]") && normalizedText.contains("\"tags\" : [ ]"),
                "unset producer collections were not serialized as empty arrays");
        require(Arrays.equals(compatible, Files.readAllBytes(fixtures.resolve("producer-compatible.json"))),
                "array-valued producer fixture drift");
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(compatible));
        var dataSource = new PGSimpleDataSource();
        dataSource.setURL("jdbc:postgresql://127.0.0.1:" + Integer.parseInt(args[0]) + "/postgres");
        dataSource.setUser("session23_fixture");
        try (var connection = dataSource.getConnection(); var s = connection.createStatement()) {
            s.execute("CREATE SCHEMA rescore_ci_00000000000000000000000000000023");
            connection.setSchema(SCHEMA);
            for (int i = 2; i < args.length; i++) s.execute(Files.readString(Path.of(args[i])));
        }

        dataSource.setCurrentSchema(SCHEMA);
        var db = new JdbcTemplate(dataSource);
        var clock = Clock.fixed(EXPORTED, ZoneOffset.UTC);
        var sessions = new SessionRegistry(clock, Duration.ofMinutes(5));
        var gate = new SessionMutationGate(sessions, clock);
        var principals = new HashMap<UUID, Principal>();
        var a = seed(db, sessions, gate, principals);
        var b = seed(db, sessions, gate, principals);
        var guard = new TenantGuard(sessions, principals::get);
        var repository = new ImportRepository(dataSource, SCHEMA);
        var service = new ImportAuditService(new LegacyResearchParser(), repository, clock);
        var controller = new ImportController(guard, gate, service);
        var evidence = new EvidenceController(guard, repository);
        var emptyInput = counts(db);

        denied("INVALID_TARGETS", () -> upload(controller, a, historicalNullable));
        denied("INVALID_TAGS", () -> upload(controller, a, historicalNullTags));
        denied("INVALID_JSON", () -> upload(controller, a, Arrays.copyOf(compatible, compatible.length - 10)));
        denied("DUPLICATE_LOG_ID", () -> upload(controller, a,
                export(List.of("example.invalid"), List.of("synthetic"), "Synthetic activity", true)));
        denied("ACCESS_DENIED", () -> controller.upload(new ServerTarget(a.scope(), 42), b.session(),
                b.csrf(), "legacy-evidence.json", "application/octet-stream", compatible.length,
                new ByteArrayInputStream(compatible)));
        require(emptyInput.equals(counts(db)), "negative cases wrote rows");
        System.out.println("NULL_TARGETS_AND_TAGS_MALFORMED_DUPLICATE_FOREIGN_UPLOAD_DENIED_NO_WRITES");

        var first = upload(controller, a, compatible);
        var source = evidence.detail(a.scope(), a.session(), SOURCE);
        require(first.counts().newSourceLogs() == 1 && first.counts().unknownOmittedLogs() == 1,
                "unexpected selected and omitted totals");
        require(first.sources().equals(List.of(new ImportAuditService.SourceReference(SOURCE, true))),
                "missing-media receipt or source UUID drift");
        require(source.sourceLogId().equals(SOURCE) && source.attachmentFilenames().equals(List.of("sample.png"))
                && source.provenance().fileSha256().equals(digest), "source detail provenance mismatch");
        var repeat = upload(controller, a, compatible);
        require(repeat.counts().batchId().equals(first.counts().batchId()) && repeat.counts().repeatedFile()
                && repeat.counts().reusedSourceLogs() == 1 && !repeat.audit().eventId().equals(first.audit().eventId()),
                "identical file failed audited replay");
        require(counts(db).equals(List.of(1L, 1L, 1L, 1L, 2L, 0L, 0L)), "unexpected replay counts");
        System.out.println("COMPATIBLE_SHA256=" + digest + " SOURCE_UUID=" + SOURCE
                + " SELECTED=1 OMITTED=1 MEDIA_FILENAME_ONLY AUDIT_ATTEMPTS=2 FINDINGS=0");

        denied("IMPORT_SCOPE_CONFLICT", () -> upload(controller, b, compatible));
        denied("IMPORT_CONTENT_CONFLICT", () -> upload(controller, a, changed));
        denied("ACCESS_DENIED", () -> evidence.detail(a.scope(), b.session(), SOURCE));
        try {
            evidence.detail(b.scope(), b.session(), SOURCE);
            throw new AssertionError("foreign source exposed");
        } catch (ApiException ex) {
            require(ex.kind() == ApiErrorKind.NOT_FOUND, "foreign source response");
        }
        require(counts(db).equals(List.of(1L, 1L, 1L, 1L, 2L, 0L, 0L)), "denials changed journal");
        var isolated = upload(controller, b, changed);
        require(!isolated.counts().batchId().equals(first.counts().batchId()) && isolated.counts().newSourceLogs() == 1,
                "same UUID under independently bound context was merged");
        require(evidence.detail(a.scope(), a.session(), SOURCE).title().equals("Synthetic activity")
                && evidence.detail(b.scope(), b.session(), SOURCE).title().equals("Changed synthetic activity"),
                "source namespaces merged");
        require(counts(db).equals(List.of(2L, 2L, 2L, 2L, 3L, 0L, 0L)), "unexpected isolated rows");
        System.out.println("SCOPE_REPLAY_CONTENT_CONFLICT_AND_FOREIGN_READ_DENIED COLLIDING_UUID_SCOPES_DISTINCT");

        UUID finding = UUID.randomUUID();
        db.update("INSERT INTO ci_findings VALUES (?, ?, ?, ?)",
                a.scope().organizationId(), a.scope().clientId(), finding, "Synthetic finding");
        db.update("INSERT INTO ci_finding_source_links VALUES (?, ?, ?, ?, ?, ?)",
                a.scope().organizationId(), a.scope().clientId(), finding, a.scope().engagementId(),
                a.scope().issuerNamespace(), SOURCE);
        require(!finding.equals(SOURCE), "finding identity unexpectedly equals the source UUID");
        require(db.queryForObject("SELECT source_log_id FROM ci_finding_source_links WHERE finding_id=?",
                UUID.class, finding).equals(SOURCE),
                "link did not retain the producer UUID");
        var c = seed(db, sessions, gate, principals);
        var normalizedReceipt = upload(controller, c, normalizedUnset);
        require(normalizedReceipt.counts().newSourceLogs() == 1,
                "normalized unset producer export failed Rescore import");
        System.out.println("EXPLICIT_TEST_SCHEMA_FINDING_LINK_RETAINS_DISTINCT_IDS");
    }
}
