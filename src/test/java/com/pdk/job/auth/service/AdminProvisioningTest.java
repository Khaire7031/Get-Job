package com.pdk.job.auth.service;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AdminProvisioningTest {
    private static final String[] ARGS = {"promote-admin", "--email", " CANDIDATE@EXAMPLE.COM "};
    private static final Map<String, String> ACTIVATED = Map.of("GJN_ADMIN_PROVISIONING_ENABLED", "true");
    private static final Map<String, String> CONFIGURED = Map.of("GJN_ADMIN_PROVISIONING_ENABLED", "true",
            "GJN_ADMIN_DB_HOST", "fixture.example.com", "GJN_ADMIN_DB_NAME", "approved",
            "GJN_ADMIN_DB_ROLE", "owner_role", "GJN_ADMIN_DB_PASSWORD", "fictional");
    private final Connection connection = mock(Connection.class);
    private final PreparedStatement lookup = mock(PreparedStatement.class);
    private final ResultSet row = mock(ResultSet.class);

    @Test
    void requiresExplicitActivationAndOnlyAcceptsAnEmailArgument() {
        assertEquals(2, AdminProvisioning.run(ARGS, Map.of()));
        assertEquals(2, AdminProvisioning.run(ARGS, ACTIVATED));
        assertEquals("candidate@example.com", AdminProvisioning.email(ARGS, ACTIVATED));
        assertThrows(IllegalArgumentException.class, () -> AdminProvisioning.email(
                new String[]{"promote-admin", "--password", "fixture"}, ACTIVATED));
        assertThrows(IllegalArgumentException.class, () -> AdminProvisioning.email(
                new String[]{"promote-admin", "--email", "invalid"}, ACTIVATED));
        assertThrows(IllegalArgumentException.class, () -> AdminProvisioning.email(new String[0], ACTIVATED));
        assertThrows(IllegalArgumentException.class, () -> AdminProvisioning.email(
                new String[]{"other-command", "--email", "candidate@example.com"}, ACTIVATED));
    }

    @Test
    void checksDatabaseAndBothRoleIdentitiesBeforeWrites() throws Exception {
        var statement = mock(Statement.class);
        when(connection.createStatement()).thenReturn(statement);
        when(statement.executeQuery(anyString())).thenReturn(row);
        when(row.next()).thenReturn(true);
        when(row.getString(1)).thenReturn("approved");
        when(row.getString(2)).thenReturn("owner_role");
        when(row.getString(3)).thenReturn("owner_role", "different_role");
        AdminProvisioning.verifyTarget(connection, "approved", "owner_role");
        assertThrows(SQLException.class, () -> AdminProvisioning.verifyTarget(connection, "approved", "owner_role"));
        verify(connection, never()).prepareStatement(anyString());
    }

    @Test
    void commandVerifiesTlsTargetAndSanitizesOutcomes() throws Exception {
        var connector = mock(AdminProvisioning.ConnectionFactory.class);
        var config = new java.util.HashMap<>(CONFIGURED);
        config.remove("GJN_ADMIN_DB_PASSWORD");
        assertEquals(2, AdminProvisioning.run(ARGS, config, connector));
        config.put("GJN_ADMIN_DB_PASSWORD", " ");
        assertEquals(2, AdminProvisioning.run(ARGS, config, connector));
        config.put("GJN_ADMIN_DB_HOST", "fixture.example.com?sslmode=disable");
        assertEquals(2, AdminProvisioning.run(ARGS, config, connector));
        verifyNoInteractions(connector);

        configureLookup();
        var target = mock(Statement.class);
        var identity = mock(ResultSet.class);
        when(connection.createStatement()).thenReturn(target);
        when(target.executeQuery(anyString())).thenReturn(identity);
        when(identity.next()).thenReturn(true, true, true, true, false);
        when(identity.getString(1)).thenReturn("approved", "approved", "different_database", "approved");
        when(identity.getString(2)).thenReturn("owner_role", "owner_role", "different_role");
        when(identity.getString(3)).thenReturn("owner_role");
        String url = "jdbc:postgresql://fixture.example.com:5432/approved"
                + "?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory&connectTimeout=10&socketTimeout=30";
        when(connector.open(url, "owner_role", "fictional")).thenReturn(connection);
        when(row.next()).thenReturn(false, true);
        when(row.getString("role")).thenReturn("ADMIN");
        assertEquals(1, AdminProvisioning.run(ARGS, CONFIGURED, connector));
        assertEquals(0, AdminProvisioning.run(ARGS, CONFIGURED, connector));
        for (int i = 0; i < 3; i++) {
            assertEquals(1, AdminProvisioning.run(ARGS, CONFIGURED, connector));
        }
        verify(connection, times(2)).prepareStatement(anyString());
    }

    @Test
    void ineligibleAndPreviouslyPromotedAccountsMakeNoWrites() throws Exception {
        configureLookup();
        when(row.next()).thenReturn(false, true);
        when(row.getString("role")).thenReturn("ADMIN");
        assertEquals(AdminProvisioning.Outcome.INELIGIBLE, AdminProvisioning.promote(connection, "fixture@example.com"));
        assertEquals(AdminProvisioning.Outcome.ALREADY_ADMIN, AdminProvisioning.promote(connection, "fixture@example.com"));
        verify(connection, times(2)).prepareStatement(anyString());
    }

    @Test
    void promotionCommitsRoleSessionRevocationAndAuditTogether() throws Exception {
        configureLookup();
        var role = mock(PreparedStatement.class);
        var sessions = mock(PreparedStatement.class);
        var tokens = mock(PreparedStatement.class);
        var audit = mock(PreparedStatement.class);
        when(connection.prepareStatement(startsWith("UPDATE users"))).thenReturn(role);
        when(connection.prepareStatement(startsWith("UPDATE refresh_sessions"))).thenReturn(sessions);
        when(connection.prepareStatement(startsWith("UPDATE refresh_tokens"))).thenReturn(tokens);
        when(connection.prepareStatement(startsWith("INSERT INTO admin_provisioning_audit"))).thenReturn(audit);
        when(role.executeUpdate()).thenReturn(1);
        when(audit.executeUpdate()).thenReturn(1, 0);
        assertEquals(AdminProvisioning.Outcome.PROMOTED, AdminProvisioning.promote(connection, "fixture@example.com"));
        var order = inOrder(role, sessions, tokens, audit, connection);
        order.verify(role).executeUpdate();
        order.verify(sessions).executeUpdate();
        order.verify(tokens).executeUpdate();
        order.verify(audit).executeUpdate();
        order.verify(connection).commit();
        assertThrows(SQLException.class, () -> AdminProvisioning.promote(connection, "fixture@example.com"));
        verify(connection).rollback();
        verify(connection).commit();
    }

    private void configureLookup() throws SQLException {
        when(connection.prepareStatement(startsWith("SELECT id, role"))).thenReturn(lookup);
        when(lookup.executeQuery()).thenReturn(row);
        when(row.next()).thenReturn(true);
        when(row.getObject("id", UUID.class)).thenReturn(UUID.randomUUID());
        when(row.getString("role")).thenReturn("CANDIDATE");
    }
}
