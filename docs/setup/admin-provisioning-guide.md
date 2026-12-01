# Provision an administrator

The application recognizes the owner-only command before Spring Boot starts.
It uses an explicit PostgreSQL target and never starts the HTTP server or
runs Flyway. Prepare V7 on the intended database under separate approval.
Use a dedicated database role with access only to the required account,
session, token and audit operations. Confirm the direct hostname, database
name and database role independently before supplying them.

In a private PowerShell process, set the following placeholders to the
approved values. Use the existing trusted Java trust store.

```powershell
$env:GJN_ADMIN_PROVISIONING_ENABLED = 'true'
$env:GJN_ADMIN_DB_HOST = '<approved direct PostgreSQL hostname>'
$env:GJN_ADMIN_DB_NAME = '<approved database>'
$env:GJN_ADMIN_DB_ROLE = '<dedicated provisioning role>'
$secret = Read-Host 'Provisioning database password' -AsSecureString
try {
    $env:GJN_ADMIN_DB_PASSWORD = [Net.NetworkCredential]::new('', $secret).Password
    java -jar target/Get-Job-Now-0.0.1-SNAPSHOT.jar promote-admin --email verified@example.com
} finally {
    Remove-Item Env:GJN_ADMIN_PROVISIONING_ENABLED,Env:GJN_ADMIN_DB_HOST,Env:GJN_ADMIN_DB_NAME,Env:GJN_ADMIN_DB_ROLE,Env:GJN_ADMIN_DB_PASSWORD
    $secret.Dispose()
}
```

The command constructs a pinned-to-input connection with `verify-full`
and checks the database, current role and session role before writes.
The operator supplies the trusted host and database values. The CLI does
not discover the target from the application environment file. Use the
actual verified account address only in your private owner session.

An eligible active candidate is promoted under a row lock. The role change,
prior session and token revocation, and sanitized audit row commit together.
The audit contains the account UUID, transition, source and timestamp.
The account keeps its ID, password hash and existing identities. A second
invocation for the same active administrator is a successful no-op.
Unknown, disabled and unverified accounts are ineligible. Exit codes are
0 for success, 1 for ineligibility or database failure, and 2 for invalid
arguments or configuration.

After promotion, authenticate again through the existing password login or
an already linked Google identity. Linking a Google identity to an existing
administrator follows the same fresh password, nonce and mailbox verification
rules as linking for a candidate. MFA and stronger administrator step-up
remain production security considerations.
