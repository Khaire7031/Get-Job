import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

class ImportJobPostsRegressionTest {
    public static void main(String[] args) throws Exception {
        transactions();
        snapshots(Path.of(args[0]), Path.of(args[1]));
        destinationGuards();
        System.out.println("Importer regression checks passed (6 transaction/lock, 7 snapshot and 7 destination cases).");
    }

    private static void destinationGuards() throws Exception {
        String host = "ep-round-king-bea5o3mz.us-east-2.aws.neon.tech";
        String url = "jdbc:postgresql://" + host + "/neondb"
                + "?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory";
        Properties config = new Properties();
        config.setProperty("DB_URL", url);
        config.setProperty("DB_USERNAME", "fictional-role");
        config.setProperty("DB_PASSWORD", "fictional-password");
        rejectTarget(() -> ImportJobPosts.validateDestination(config));
        config.setProperty("MIGRATION_EXPECTED_DB_ROLE", "wrong-role");
        rejectTarget(() -> ImportJobPosts.validateDestination(config));
        config.setProperty("MIGRATION_EXPECTED_DB_ROLE", "fictional-role");
        var destination = ImportJobPosts.validateDestination(config);
        check("fictional-role".equals(destination.expectedRole()));
        config.setProperty("DB_URL", url.replace(host, "unapproved.example.com"));
        rejectTarget(() -> ImportJobPosts.validateDestination(config));
        config.setProperty("DB_URL", url.replace("verify-full", "require"));
        rejectTarget(() -> ImportJobPosts.validateDestination(config));
        ImportJobPosts.verifyConnectedRole(roleConnection("fictional-role", "fictional-role"),
                destination.expectedRole());
        rejectTarget(() -> {
            ImportJobPosts.verifyConnectedRole(roleConnection("fictional-role", "wrong-role"),
                    destination.expectedRole());
            throw new AssertionError("Migration would have proceeded after role mismatch");
        });
    }

    private static void rejectTarget(ImportJobPosts.TransactionWork<?> action) throws Exception {
        var result = failure(action);
        check(result instanceof ImportJobPosts.ImportFailure rejected
                && rejected.reason == ImportJobPosts.FailureReason.TARGET_CONFIG);
    }

    private static Connection roleConnection(String activeRole, String sessionRole) {
        ClassLoader loader = ImportJobPostsRegressionTest.class.getClassLoader();
        ResultSet result = (ResultSet) Proxy.newProxyInstance(loader, new Class<?>[]{ResultSet.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "next" -> true;
                    case "getString" -> ((Integer) args[0] == 1) ? activeRole : sessionRole;
                    case "close" -> null;
                    default -> throw new AssertionError("Unexpected role result operation");
                });
        Statement statement = (Statement) Proxy.newProxyInstance(loader, new Class<?>[]{Statement.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "executeQuery" -> {
                        check("SELECT current_user, session_user".equals(args[0]));
                        yield result;
                    }
                    case "close" -> null;
                    default -> throw new AssertionError("Role preflight must only execute a read query");
                });
        return (Connection) Proxy.newProxyInstance(loader, new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    check("createStatement".equals(method.getName()));
                    return statement;
                });
    }

    private static void transactions() throws Exception {
        var jdbc = new FakeJdbc();
        check("result".equals(ImportJobPosts.inTransaction(jdbc.connection(), false, () -> "result")));
        check(jdbc.calls.equals(List.of("auto:false", "commit", "auto:true")));

        var original = new SQLException("fictional migration failure");
        jdbc = new FakeJdbc();
        var successRollback = jdbc;
        check(failure(() -> ImportJobPosts.inTransaction(successRollback.connection(), false,
                () -> { throw original; })) == original);
        check(jdbc.calls.equals(List.of("auto:false", "rollback", "auto:true")));

        jdbc = new FakeJdbc();
        jdbc.failRollback = true;
        var failedRollback = jdbc;
        check(failure(() -> ImportJobPosts.inTransaction(failedRollback.connection(), false,
                () -> { throw original; })) == original);
        check(original.getSuppressed().length == 1);
        check(jdbc.calls.equals(List.of("auto:false", "rollback", "close")));

        jdbc = new FakeJdbc();
        jdbc.failCommit = true;
        var failedCommit = jdbc;
        var uncertain = failure(() -> ImportJobPosts.inTransaction(failedCommit.connection(), false, () -> null));
        check(uncertain instanceof ImportJobPosts.CommitUncertain && uncertain.getCause() == jdbc.commitError);
        check(jdbc.calls.equals(List.of("auto:false", "commit", "rollback", "close")));

        jdbc = new FakeJdbc();
        jdbc.failRollback = true;
        var failedDryRun = jdbc;
        check(failure(() -> ImportJobPosts.inTransaction(failedDryRun.connection(), true, () -> null))
                == jdbc.rollbackError);
        check(jdbc.calls.equals(List.of("auto:false", "rollback", "close")));

        var busy = new FakeJdbc();
        busy.failLock = true;
        Connection connection = busy.connection();
        var timeout = failure(() -> ImportJobPosts.inTransaction(connection, false, () -> {
            ImportJobPosts.configureLock(connection, "public.job_posts", false);
            return null;
        }));
        check(timeout instanceof SQLException sql && "55P03".equals(sql.getSQLState()));
        check(busy.calls.equals(List.of("auto:false", "SET LOCAL lock_timeout = '5s'",
                "LOCK TABLE public.job_posts IN SHARE ROW EXCLUSIVE MODE", "rollback", "auto:true")));
    }

    private static void snapshots(Path dir, Path ddl) throws Exception {
        UUID id = UUID.randomUUID();
        Path snapshot = dir.resolve("fixture.sqlite");
        Path other = dir.resolve("different.sqlite");
        Path baseline = dir.resolve("fixture.json");
        fixture(snapshot, ddl, id, "fictional original");
        fixture(other, ddl, id, "fictional different");
        String fingerprint = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(snapshot)));
        String rows = "\"rows\":[{\"id\":\"" + id + "\",\"createdAt\":null,\"updatedAt\":null}]";
        String valid = "{\"version\":1,\"snapshotSha256\":\"" + fingerprint + "\"," + rows + "}";
        Files.writeString(baseline, valid);
        check(ImportJobPosts.readSource(snapshot, baseline).get(0).id().equals(id));
        reject(other, baseline, ImportJobPosts.FailureReason.SNAPSHOT_FINGERPRINT);

        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + snapshot);
                Statement s = c.createStatement()) {
            s.executeUpdate("UPDATE job_posts SET job_title = 'fictional changed'");
        }
        reject(snapshot, baseline, ImportJobPosts.FailureReason.SNAPSHOT_FINGERPRINT);

        // The CLI has no usable destination configuration. Rejection must occur in source validation.
        var cli = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java.exe").toString(),
                "-cp", System.getProperty("java.class.path"), "ImportJobPosts", "Import",
                dir.resolve("nonexistent.env").toString(), snapshot.toString(), baseline.toString())
                .redirectErrorStream(true).start();
        String output = new String(cli.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        check(cli.waitFor() == 1 && output.contains("source validation (SNAPSHOT_FINGERPRINT)"));

        Files.writeString(baseline, "{\"version\":1," + rows + "}");
        reject(snapshot, baseline, ImportJobPosts.FailureReason.SNAPSHOT_FINGERPRINT);
        Files.writeString(baseline, valid.replace(fingerprint, "invalid"));
        reject(snapshot, baseline, ImportJobPosts.FailureReason.SNAPSHOT_FINGERPRINT);
        Files.writeString(baseline, valid.replace("\"version\":1", "\"version\":2"));
        reject(snapshot, baseline, ImportJobPosts.FailureReason.SOURCE_BASELINE);
    }

    private static void fixture(Path path, Path ddl, UUID id, String title) throws Exception {
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + path);
                Statement s = c.createStatement()) {
            s.execute(Files.readString(ddl).replace("timestamp(6) without time zone", "timestamp"));
            try (var insert = c.prepareStatement("INSERT INTO job_posts(id, job_title) VALUES(?, ?)")) {
                insert.setBytes(1, ByteBuffer.allocate(16).putLong(id.getMostSignificantBits())
                        .putLong(id.getLeastSignificantBits()).array());
                insert.setString(2, title);
                check(insert.executeUpdate() == 1);
            }
        }
    }

    private static void reject(Path source, Path baseline, ImportJobPosts.FailureReason reason) throws Exception {
        var result = failure(() -> ImportJobPosts.readSource(source, baseline));
        check(result instanceof ImportJobPosts.ImportFailure rejected && rejected.reason == reason);
    }

    private static Exception failure(ImportJobPosts.TransactionWork<?> action) throws Exception {
        try {
            action.run();
        } catch (Exception expected) {
            return expected;
        }
        throw new AssertionError("Expected operation to fail");
    }

    private static void check(boolean valid) {
        if (!valid) {
            throw new AssertionError("Importer regression check failed");
        }
    }

    private static final class FakeJdbc {
        final List<String> calls = new ArrayList<>();
        final SQLException rollbackError = new SQLException("fictional rollback failure");
        final SQLException commitError = new SQLException("fictional commit failure");
        boolean failRollback;
        boolean failCommit;
        boolean failLock;

        Connection connection() {
            return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{Connection.class}, (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "setAutoCommit" -> calls.add("auto:" + args[0]);
                            case "commit" -> {
                                calls.add("commit");
                                if (failCommit) throw commitError;
                            }
                            case "rollback" -> {
                                calls.add("rollback");
                                if (failRollback) throw rollbackError;
                            }
                            case "close" -> calls.add("close");
                            case "createStatement" -> { return statement(); }
                            default -> throw new AssertionError("Unexpected JDBC operation");
                        }
                        return null;
                    });
        }

        private Statement statement() {
            return (Statement) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{Statement.class}, (proxy, method, args) -> {
                        if ("close".equals(method.getName())) return null;
                        if (!"execute".equals(method.getName())) throw new AssertionError("Unexpected SQL operation");
                        String sql = (String) args[0];
                        calls.add(sql);
                        if (failLock && sql.startsWith("LOCK TABLE")) throw new SQLException("fictional lock timeout", "55P03");
                        return false;
                    });
        }
    }
}
