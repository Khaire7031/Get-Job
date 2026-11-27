import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class ImportJobPosts {
    private static final String JOBS = "public.job_posts";
    private static final String TEST_JOBS = "pg_temp.gjn_import_test";
    private static final String TEXT_FIELDS = """
            source_platform post_url original_post_text post_image_url posted_by_name
            posted_by_linkedin posted_by_designation posted_by_image_url posted_date_text visibility
            company_name company_linkedin_url company_website job_title location work_mode employment_type
            experience salary domain project job_description key_skills hashtags hr_name hr_first_name
            hr_last_name hr_designation hr_linkedin_url hr_email additional_contacts application_email
            application_url application_instructions application_deadline status
            """;
    private static final List<String> TEXT_COLUMNS = List.of(TEXT_FIELDS.strip().split("\\s+"));
    private static final String PROJECTION = "id, created_at, updated_at, " + String.join(", ", TEXT_COLUMNS);
    private static final String DEV_HOST = "ep-round-king-bea5o3mz";
    private static final String VERIFIED_TLS =
            "sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory";

    record Timestamps(LocalDateTime created, LocalDateTime updated) {}
    record Job(UUID id, Timestamps timestamps, Map<String, String> text) {}

    enum FailureReason {
        SOURCE_INTEGRITY, SOURCE_SCHEMA, SOURCE_BASELINE, SOURCE_DUPLICATE, SNAPSHOT_FINGERPRINT,
        TARGET_CONFIG, TARGET_SCHEMA, UUID_CONFLICT, URL_CONFLICT, VERIFICATION, SELF_TEST
    }

    static final class ImportFailure extends Exception {
        final FailureReason reason;

        ImportFailure(FailureReason reason) {
            this.reason = reason;
        }
    }

    public static void main(String[] args) {
        String stage = "source validation";
        try {
            require(args.length == 2 && "SelfTest".equals(args[0])
                    || args.length == 4 && Set.of("DryRun", "Import").contains(args[0]),
                    FailureReason.SOURCE_BASELINE);
            boolean selfTest = "SelfTest".equals(args[0]);
            boolean dryRun = "DryRun".equals(args[0]);
            List<Job> jobs = selfTest ? List.of() : readSource(Path.of(args[2]), Path.of(args[3]));
            if (!selfTest) {
                System.out.println("Source integrity and API baseline verified; rows=" + jobs.size());
            }
            stage = "development connection and schema verification";
            Properties config = new Properties();
            try (var input = Files.newInputStream(Path.of(args[1]))) {
                config.load(input);
            }
            Destination destination = validateDestination(config);
            try (Connection target = DriverManager.getConnection(
                    destination.url(), destination.username(), config.getProperty("DB_PASSWORD"))) {
                inTransaction(target, true, () -> {
                    configureLock(target, JOBS, true);
                    verifyConnectedRole(target, destination.expectedRole());
                    verifySchema(target);
                    return null;
                });
                System.out.println("Verified approved development endpoint, PostgreSQL 18 and Flyway V1");
                stage = "migration transaction";
                if (selfTest) {
                    selfTest(target);
                } else {
                    migrate(target, JOBS, jobs, dryRun);
                }
            }
        } catch (Exception failure) {
            String reason = failure.getClass().getSimpleName();
            if (failure instanceof ImportFailure rejected) {
                reason = rejected.reason.name();
            } else if (failure instanceof CommitUncertain) {
                reason = "COMMIT_OUTCOME_UNCERTAIN; verify destination before retrying";
            } else if (failure instanceof SQLException sql) {
                if ("55P03".equals(sql.getSQLState())) {
                    reason = "LOCK_TIMEOUT (5 seconds)";
                } else {
                    reason = "SQLSTATE " + sql.getSQLState();
                }
            }
            System.err.println("Migration stopped during " + stage + " (" + reason + ").");
            System.exit(1);
        }
    }

    static List<Job> readSource(Path backup, Path baseline) throws Exception {
        Path original = Path.of("getjobnow.db");
        require(Files.isRegularFile(backup) && (!Files.exists(original) || !Files.isSameFile(backup, original)),
                FailureReason.SOURCE_INTEGRITY);
        var mapper = JsonMapper.builder().build();
        JsonNode json = mapper.readTree(Files.readAllBytes(baseline));
        String fingerprint = snapshotFingerprint(json);
        Path workingCopy = Files.createTempFile(backup.getParent(), "gjn-import-", ".sqlite");
        try {
            Files.copy(backup, workingCopy, StandardCopyOption.REPLACE_EXISTING);
            verifyFingerprint(workingCopy, fingerprint);
            return readSnapshot(workingCopy, json.path("rows"));
        } finally {
            Files.deleteIfExists(workingCopy);
        }
    }

    static String snapshotFingerprint(JsonNode baseline) throws ImportFailure {
        require(baseline.path("version").isIntegralNumber()
                && "1".equals(baseline.path("version").asString())
                && baseline.path("rows").isArray(), FailureReason.SOURCE_BASELINE);
        JsonNode fingerprint = baseline.path("snapshotSha256");
        require(fingerprint.isString() && fingerprint.asString().matches("(?i)[a-f0-9]{64}"),
                FailureReason.SNAPSHOT_FINGERPRINT);
        return fingerprint.asString();
    }

    static void verifyFingerprint(Path snapshot, String expected) throws Exception {
        MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
        try (var input = new DigestInputStream(Files.newInputStream(snapshot), sha256)) {
            input.transferTo(java.io.OutputStream.nullOutputStream());
        }
        require(HexFormat.of().formatHex(sha256.digest()).equalsIgnoreCase(expected),
                FailureReason.SNAPSHOT_FINGERPRINT);
    }

    private static List<Job> readSnapshot(Path backup, Iterable<JsonNode> baselineRows) throws Exception {
        Map<UUID, Timestamps> expected = new HashMap<>();
        for (JsonNode row : baselineRows) {
            UUID id = UUID.fromString(row.path("id").asString());
            require(expected.putIfAbsent(id, new Timestamps(
                    parseTimestamp(row.path("createdAt")), parseTimestamp(row.path("updatedAt")))) == null,
                    FailureReason.SOURCE_BASELINE);
        }

        List<Job> jobs = new ArrayList<>();
        Set<String> urls = new HashSet<>();
        try (Connection sqlite = DriverManager.getConnection("jdbc:sqlite:" + backup.toUri() + "?mode=ro&immutable=1");
                var statement = sqlite.createStatement()) {
            try (var result = statement.executeQuery("PRAGMA integrity_check")) {
                require(result.next() && "ok".equals(result.getString(1)) && !result.next(),
                        FailureReason.SOURCE_INTEGRITY);
            }
            try (var result = statement.executeQuery("SELECT * FROM job_posts")) {
                Set<String> columns = new HashSet<>();
                var metadata = result.getMetaData();
                for (int i = 1; i <= metadata.getColumnCount(); i++) {
                    columns.add(metadata.getColumnName(i));
                }
                require(columns.equals(Set.of(PROJECTION.split(", "))), FailureReason.SOURCE_SCHEMA);
            }
            try (var result = statement.executeQuery("SELECT " + PROJECTION + " FROM job_posts ORDER BY id")) {
                while (result.next()) {
                    byte[] bytes = result.getBytes("id");
                    require(bytes != null && bytes.length == 16 && result.getObject("id") instanceof byte[],
                            FailureReason.SOURCE_BASELINE);
                    ByteBuffer uuidBytes = ByteBuffer.wrap(bytes);
                    UUID id = new UUID(uuidBytes.getLong(), uuidBytes.getLong());
                    Timestamps times = expected.remove(id);
                    require(times != null
                            && (result.getObject("created_at") == null) == (times.created() == null)
                            && (result.getObject("updated_at") == null) == (times.updated() == null),
                            FailureReason.SOURCE_BASELINE);
                    Map<String, String> fields = readText(result);
                    String url = fields.get("post_url");
                    require(url == null || urls.add(url), FailureReason.SOURCE_DUPLICATE);
                    jobs.add(new Job(id, times, fields));
                }
            }
        }
        require(expected.isEmpty(), FailureReason.SOURCE_BASELINE);
        return jobs;
    }

    private static LocalDateTime parseTimestamp(JsonNode node) throws Exception {
        if (node.isNull()) {
            return null;
        }
        require(node.isString(), FailureReason.SOURCE_BASELINE);
        LocalDateTime time = LocalDateTime.parse(node.asString());
        require(time.getNano() % 1000 == 0, FailureReason.SOURCE_BASELINE);
        return time;
    }

    record Destination(String url, String username, String expectedRole) {}

    static Destination validateDestination(Properties config) throws ImportFailure {
        String url = config.getProperty("DB_URL", "");
        String hostPattern = DEV_HOST + "\\.(?:[a-z0-9-]+\\.)*us-east-2\\.aws\\.neon\\.tech";
        String prefix = "jdbc:postgresql://" + hostPattern + "/neondb\\?";
        String urlPattern = prefix + java.util.regex.Pattern.quote(VERIFIED_TLS) + "(?:&connectTimeout=15)?";
        String password = config.getProperty("DB_PASSWORD", "");
        String username = config.getProperty("DB_USERNAME", "");
        String expectedRole = config.getProperty("MIGRATION_EXPECTED_DB_ROLE", "");
        require(url.matches(urlPattern) && !expectedRole.isBlank() && expectedRole.equals(username)
                && !password.isBlank(), FailureReason.TARGET_CONFIG);
        return new Destination(url, username, expectedRole);
    }

    static void verifyConnectedRole(Connection connection, String expectedRole) throws Exception {
        try (var statement = connection.createStatement();
                var result = statement.executeQuery("SELECT current_user, session_user")) {
            require(result.next() && expectedRole.equals(result.getString(1))
                    && expectedRole.equals(result.getString(2)), FailureReason.TARGET_CONFIG);
        }
    }

    private static void verifySchema(Connection connection) throws Exception {
        try (var statement = connection.createStatement()) {
            try (var result = statement.executeQuery("""
                    SELECT current_database(), current_setting('server_version_num')::int / 10000,
                      EXISTS (SELECT FROM public.flyway_schema_history WHERE version = '1' AND success)
                    """)) {
                require(result.next() && "neondb".equals(result.getString(1))
                        && result.getInt(2) == 18 && result.getBoolean(3), FailureReason.TARGET_SCHEMA);
            }
            Map<String, String> expected = new HashMap<>();
            TEXT_COLUMNS.forEach(column -> expected.put(column, "text:YES"));
            expected.put("id", "uuid:NO");
            expected.put("created_at", "timestamp without time zone:YES");
            expected.put("updated_at", "timestamp without time zone:YES");
            try (var result = statement.executeQuery("""
                    SELECT column_name, data_type, is_nullable FROM information_schema.columns
                    WHERE table_schema = 'public' AND table_name = 'job_posts'
                    """)) {
                while (result.next()) {
                    require(Objects.equals(expected.remove(result.getString(1)),
                            result.getString(2) + ":" + result.getString(3)), FailureReason.TARGET_SCHEMA);
                }
            }
            require(expected.isEmpty(), FailureReason.TARGET_SCHEMA);
            try (var result = statement.executeQuery("""
                    SELECT pg_get_constraintdef(oid) FROM pg_constraint
                    WHERE conrelid = 'public.job_posts'::regclass
                      AND (contype = 'p' OR conname = 'uq_job_posts_post_url')
                    """)) {
                Set<String> definitions = new HashSet<>();
                while (result.next()) {
                    definitions.add(result.getString(1));
                }
                require(definitions.equals(Set.of("PRIMARY KEY (id)", "UNIQUE (post_url)")),
                        FailureReason.TARGET_SCHEMA);
            }
        }
    }

    private static void migrate(Connection target, String table, List<Job> jobs, boolean dryRun) throws Exception {
        target.setReadOnly(dryRun);
        target.setTransactionIsolation(dryRun ? Connection.TRANSACTION_REPEATABLE_READ
                : Connection.TRANSACTION_READ_COMMITTED);
        Summary summary = inTransaction(target, dryRun, () -> {
            configureLock(target, table, dryRun);
            long before = count(target, table);
            int added = 0;
            int skipped = 0;
            String values = String.join(", ", Collections.nCopies(TEXT_COLUMNS.size() + 3, "?"));
            try (var find = target.prepareStatement("SELECT " + PROJECTION + " FROM " + table + " WHERE id = ?");
                    var byUrl = target.prepareStatement("SELECT 1 FROM " + table + " WHERE post_url = ?");
                    var insert = target.prepareStatement("INSERT INTO " + table + " (" + PROJECTION + ") VALUES (" + values + ")")) {
                for (Job job : jobs) {
                    Job existing = findJob(find, job.id());
                    if (existing != null) {
                        require(job.equals(existing), FailureReason.UUID_CONFLICT);
                        skipped++;
                        continue;
                    }
                    String url = job.text().get("post_url");
                    if (url != null) {
                        byUrl.setString(1, url);
                        try (var result = byUrl.executeQuery()) {
                            require(!result.next(), FailureReason.URL_CONFLICT);
                        }
                    }
                    if (!dryRun) {
                        insert.setObject(1, job.id());
                        insert.setObject(2, job.timestamps().created(), Types.TIMESTAMP);
                        insert.setObject(3, job.timestamps().updated(), Types.TIMESTAMP);
                        for (int i = 0; i < TEXT_COLUMNS.size(); i++) {
                            insert.setString(i + 4, job.text().get(TEXT_COLUMNS.get(i)));
                        }
                        require(insert.executeUpdate() == 1, FailureReason.VERIFICATION);
                    }
                    added++;
                }
                if (!dryRun) {
                    for (Job job : jobs) {
                        require(job.equals(findJob(find, job.id())), FailureReason.VERIFICATION);
                    }
                }
            }
            long after = count(target, table);
            require(after == before + (dryRun ? 0 : added), FailureReason.VERIFICATION);
            return new Summary(before, after, added, skipped);
        });
        System.out.printf(Locale.ROOT,
                    "%s: source=%d, destinationBefore=%d, %s=%d, identical=%d, destinationAfter=%d, unrelated=%d%n",
                    dryRun ? "Dry run" : "Committed", jobs.size(), summary.before(),
                    dryRun ? "wouldInsert" : "inserted", summary.added(), summary.skipped(),
                    summary.after(), summary.after() - summary.skipped() - (dryRun ? 0 : summary.added()));
    }

    record Summary(long before, long after, int added, int skipped) {}

    static void configureLock(Connection target, String table, boolean dryRun) throws SQLException {
        try (var statement = target.createStatement()) {
            statement.execute("SET LOCAL lock_timeout = '5s'");
            if (!dryRun) {
                statement.execute("LOCK TABLE " + table + " IN SHARE ROW EXCLUSIVE MODE");
            }
        }
    }

    interface TransactionWork<T> {
        T run() throws Exception;
    }

    static final class CommitUncertain extends Exception {
        CommitUncertain(SQLException cause) {
            super(cause);
        }
    }

    static <T> T inTransaction(Connection target, boolean dryRun, TransactionWork<T> work) throws Exception {
        target.setAutoCommit(false);
        T result;
        try {
            result = work.run();
        } catch (Exception original) {
            if (rollbackAfterFailure(target, original)) {
                try {
                    target.setAutoCommit(true);
                } catch (SQLException cleanup) {
                    original.addSuppressed(cleanup);
                    discard(target, original);
                }
            }
            throw original;
        }
        if (dryRun) {
            try {
                target.rollback();
            } catch (SQLException original) {
                discard(target, original);
                throw original;
            }
        } else {
            try {
                target.commit();
            } catch (SQLException original) {
                CommitUncertain uncertain = new CommitUncertain(original);
                if (rollbackAfterFailure(target, uncertain)) {
                    discard(target, uncertain);
                }
                throw uncertain;
            }
        }
        target.setAutoCommit(true);
        return result;
    }

    private static boolean rollbackAfterFailure(Connection target, Exception original) {
        try {
            target.rollback();
            return true;
        } catch (SQLException rollback) {
            original.addSuppressed(rollback);
            discard(target, original);
            return false;
        }
    }

    private static void discard(Connection target, Exception original) {
        try {
            target.close();
        } catch (SQLException close) {
            original.addSuppressed(close);
        }
    }

    private static Job findJob(java.sql.PreparedStatement find, UUID id) throws SQLException {
        find.setObject(1, id);
        try (var result = find.executeQuery()) {
            return result.next() ? new Job(result.getObject("id", UUID.class),
                    new Timestamps(result.getObject("created_at", LocalDateTime.class),
                            result.getObject("updated_at", LocalDateTime.class)), readText(result)) : null;
        }
    }

    private static Map<String, String> readText(ResultSet result) throws SQLException {
        Map<String, String> fields = new HashMap<>();
        for (String column : TEXT_COLUMNS) {
            fields.put(column, result.getString(column));
        }
        return fields;
    }

    private static long count(Connection target, String table) throws SQLException {
        try (var statement = target.createStatement();
                var result = statement.executeQuery("SELECT count(*) FROM " + table)) {
            result.next();
            return result.getLong(1);
        }
    }

    private static void selfTest(Connection target) throws Exception {
        inTransaction(target, false, () -> {
            configureLock(target, TEST_JOBS, true);
            try (var statement = target.createStatement()) {
                statement.execute("CREATE TEMP TABLE gjn_import_test (LIKE public.job_posts INCLUDING ALL)");
            }
            return null;
        });
        Timestamps times = new Timestamps(LocalDateTime.of(2026, 1, 1, 12, 0, 0, 123456000), null);
        UUID id = UUID.randomUUID();
        Job seed = fictional(id, times, "https://example.com/seed", "seed");
        Job first = fictional(UUID.randomUUID(), times, "https://example.com/first", "first");
        migrate(target, TEST_JOBS, List.of(seed), false);
        migrate(target, TEST_JOBS, List.of(seed), false);
        for (var reason : List.of(FailureReason.UUID_CONFLICT, FailureReason.URL_CONFLICT)) {
            Job conflict = fictional(reason == FailureReason.UUID_CONFLICT ? id : UUID.randomUUID(),
                    times, "https://example.com/seed", "conflict");
            try {
                migrate(target, TEST_JOBS, List.of(first, conflict), false);
                throw new ImportFailure(FailureReason.SELF_TEST);
            } catch (ImportFailure failure) {
                require(failure.reason == reason, FailureReason.SELF_TEST);
            }
            try (var find = target.prepareStatement("SELECT " + PROJECTION + " FROM " + TEST_JOBS + " WHERE id = ?")) {
                require(count(target, TEST_JOBS) == 1 && seed.equals(findJob(find, id))
                        && findJob(find, first.id()) == null, FailureReason.SELF_TEST);
            }
            System.out.println(reason + ": rejected; preceding insert rolled back; seed unchanged.");
        }
    }

    private static Job fictional(UUID id, Timestamps times, String url, String title) {
        Map<String, String> fields = new HashMap<>();
        TEXT_COLUMNS.forEach(column -> fields.put(column, null));
        fields.put("post_url", url);
        fields.put("job_title", title);
        fields.put("key_skills", "[\"Java\"]");
        return new Job(id, times, fields);
    }

    private static void require(boolean valid, FailureReason reason) throws ImportFailure {
        if (!valid) {
            throw new ImportFailure(reason);
        }
    }
}
