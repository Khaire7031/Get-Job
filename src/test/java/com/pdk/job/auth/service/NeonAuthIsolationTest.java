package com.pdk.job.auth.service;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.security.KeyStore;
import java.sql.*;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.*;
import javax.net.ssl.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static com.pdk.job.auth.service.NeonAuthIsolation.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NeonAuthIsolationTest {
    @TempDir Path temporary;

    @Test
    void requiresExactApprovedProviderProjectBranchAndPin() {
        assertDoesNotThrow(() -> verifyLaunch("neon-disposable", PROJECT, BRANCH, HOST, URL));
        assertThrows(IllegalStateException.class, () -> verifyLaunch("other-provider", PROJECT, BRANCH, HOST, URL));
        assertThrows(IllegalStateException.class, () -> verifyLaunch("neon-disposable", "other-project", BRANCH, HOST, URL));
        for (String branch : new String[]{"br-broad-pine-bec1uzvl", "br-rapid-resonance-be8w29w7", "other"}) {
            assertThrows(IllegalStateException.class, () -> verifyLaunch("neon-disposable", PROJECT, branch, HOST, URL));
        }
        for (String endpoint : new String[]{"ep-production-fixture.neon.tech", "ep-development-fixture.neon.tech",
                "ep-round-king-bea5o3mz.c-9.us-east-2.aws.neon.tech", HOST.replace(".c-", "-pooler.c-")}) {
            assertThrows(IllegalStateException.class, () -> verifyLaunch("neon-disposable", PROJECT, BRANCH,
                    endpoint, URL.replace(HOST, endpoint)));
        }
    }

    @Test
    void rejectsWeakerOrOverriddenJdbcTlsConfiguration() {
        for (String mode : new String[]{"require", "verify-ca", "prefer", "disable"}) {
            assertThrows(IllegalStateException.class, () ->
                    verifyLaunch("neon-disposable", PROJECT, BRANCH, HOST, URL.replace("verify-full", mode)));
        }
        for (String url : new String[]{URL.substring(0, URL.indexOf('?')),
                URL.replace("org.postgresql.ssl.DefaultJavaSSLFactory", "org.postgresql.ssl.NonValidatingFactory"),
                URL + "&sslhostnameverifier=fixture.Bypass"}) {
            assertThrows(IllegalStateException.class, () -> verifyLaunch("neon-disposable", PROJECT, BRANCH, HOST, url));
        }
    }

    @Test
    void verifiesDatabaseAndBothRoleIdentities() {
        assertDoesNotThrow(() -> verifyIdentity(DATABASE, ROLE, ROLE));
        assertThrows(IllegalStateException.class, () -> verifyIdentity("other", ROLE, ROLE));
        assertThrows(IllegalStateException.class, () -> verifyIdentity(DATABASE, "other", ROLE));
        assertThrows(IllegalStateException.class, () -> verifyIdentity(DATABASE, ROLE, "other"));
        assertThrows(IllegalStateException.class, () -> verifyIdentity(null, ROLE, ROLE));
    }

    @Test
    void missingIncorrectOrMultipleMarkersFailClosed() {
        assertDoesNotThrow(() -> verifyMarker(1, 1));
        assertThrows(IllegalStateException.class, () -> verifyMarker(0, 0));
        assertThrows(IllegalStateException.class, () -> verifyMarker(1, 0));
        assertThrows(IllegalStateException.class, () -> verifyMarker(2, 1));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 2})
    void unexpectedMarkerRowCountRollsBack(int rows) throws Exception {
        var connection = mock(Connection.class);
        var stmt = mock(Statement.class);
        var result = mock(ResultSet.class);
        when(connection.createStatement()).thenReturn(stmt);
        when(stmt.executeQuery("SELECT count(*) FROM public.gjn_auth_integration_marker")).thenReturn(result);
        when(result.next()).thenReturn(true);
        when(result.getLong(1)).thenReturn((long) rows);
        assertThrows(IllegalStateException.class, () -> rotate(connection, UUID.randomUUID()));
        verify(connection).rollback();
        verify(connection, never()).prepareStatement(anyString());
        verify(connection, never()).commit();
    }

    @Test
    void lockTimeoutRollsBackBeforeUpdate() throws Exception {
        var connection = mock(Connection.class);
        var stmt = mock(Statement.class);
        when(connection.createStatement()).thenReturn(stmt);
        when(stmt.execute(startsWith("LOCK TABLE"))).thenThrow(new SQLException("fixture", "55P03"));
        assertThrows(SQLException.class, () -> rotate(connection, UUID.randomUUID()));
        verify(connection).rollback();
        verify(connection, never()).prepareStatement(anyString());
        verify(connection, never()).commit();
    }

    @Test
    void mismatchAfterUpdateRollsBackInsteadOfCommitting() throws Exception {
        var connection = mock(Connection.class);
        var stmt = mock(Statement.class);
        var updated = mock(PreparedStatement.class);
        var checked = mock(PreparedStatement.class);
        var result = mock(ResultSet.class);
        when(connection.createStatement()).thenReturn(stmt);
        when(stmt.executeQuery("SELECT count(*) FROM public.gjn_auth_integration_marker")).thenReturn(result);
        when(result.next()).thenReturn(true);
        when(result.getLong(1)).thenReturn(1L);
        when(connection.prepareStatement(startsWith("UPDATE"))).thenReturn(updated);
        when(updated.executeUpdate()).thenReturn(1);
        when(connection.prepareStatement(startsWith("SELECT count(*)"))).thenReturn(checked);
        when(checked.executeQuery()).thenReturn(result);
        assertThrows(IllegalStateException.class, () -> rotate(connection, UUID.randomUUID()));
        verify(connection).rollback();
        verify(connection, never()).commit();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void pgJdbcRejectsUntrustedCertificateAndWrongHostname(boolean trustedChain) throws Exception {
        var keytool = Path.of(System.getProperty("java.home"), "bin", "keytool");
        var store = temporary.resolve("fixture.p12");
        String password = "fixture-password";
        run(keytool, "-genkeypair", "-alias", "fixture", "-keyalg", "RSA", "-dname", "CN=wrong.invalid",
                "-ext", "SAN=dns:wrong.invalid", "-validity", "2", "-storetype", "PKCS12",
                "-keystore", store.toString(), "-storepass", password);
        var cert = temporary.resolve("fixture.pem");
        run(keytool, "-exportcert", "-rfc", "-alias", "fixture", "-keystore", store.toString(),
                "-storepass", password, "-file", cert.toString());
        var keys = KeyStore.getInstance("PKCS12");
        try (var data = Files.newInputStream(store)) {
            keys.load(data, password.toCharArray());
        }
        var manager = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        manager.init(keys, password.toCharArray());
        var tls = SSLContext.getInstance("TLS");
        tls.init(manager.getKeyManagers(), null, null);
        var peer = Executors.newSingleThreadExecutor();
        try (var listener = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            var served = peer.submit(() -> {
                try (var socket = listener.accept()) {
                    socket.setSoTimeout(5000);
                    var input = new DataInputStream(socket.getInputStream());
                    assertEquals(8, input.readInt());
                    assertEquals(80877103, input.readInt());
                    socket.getOutputStream().write('S');
                    try (var ssl = (SSLSocket) tls.getSocketFactory().createSocket(socket, "127.0.0.1",
                            listener.getLocalPort(), false)) {
                        ssl.setUseClientMode(false);
                        try {
                            ssl.startHandshake();
                        } catch (SSLException | SocketException rejectedByClient) {
                            // Windows can report the rejected TLS handshake as a TCP abort.
                        }
                    }
                }
                return null;
            });
            var props = new Properties();
            props.setProperty("user", ROLE);
            props.setProperty("sslmode", "verify-full");
            props.setProperty("connectTimeout", "5");
            props.setProperty("socketTimeout", "5");
            if (trustedChain) {
                props.setProperty("sslrootcert", cert.toString());
            } else {
                props.setProperty("sslfactory", "org.postgresql.ssl.DefaultJavaSSLFactory");
            }
            var failure = assertThrows(SQLException.class, () -> DriverManager.getConnection(
                    "jdbc:postgresql://127.0.0.1:" + listener.getLocalPort() + "/" + DATABASE, props));
            assertTrue(trustedChain ? failure.getMessage().contains("hostname") :
                    failure.getCause() instanceof SSLHandshakeException, failure::getMessage);
            served.get(10, TimeUnit.SECONDS);
        } finally {
            peer.shutdownNow();
        }
    }

    private static void run(Path command, String... args) throws Exception {
        var segments = new java.util.ArrayList<String>();
        segments.add(command.toString());
        segments.addAll(java.util.List.of(args));
        var process = new ProcessBuilder(segments).redirectErrorStream(true).start();
        assertTrue(process.waitFor(15, TimeUnit.SECONDS));
        assertEquals(0, process.exitValue());
    }
}
