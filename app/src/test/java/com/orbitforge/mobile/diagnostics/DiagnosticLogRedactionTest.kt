package com.orbitforge.mobile.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticLogRedactionTest {
    @Test
    fun redactsBearerToken() {
        val result = DiagnosticLog.redact("Authorization: Bearer abcdefghijklmnop")
        assertFalse(result.contains("abcdefghijklmnop"))
        assertTrue(result.contains("[REDACTED]"))
    }

    @Test
    fun redactsAccessTokensAndPasswords() {
        val result = DiagnosticLog.redact("access_token=private-value password=private-password")
        assertFalse(result.contains("private-value"))
        assertFalse(result.contains("private-password"))
    }

    @Test
    fun redactsApiKeyLikeStrings() {
        val result = DiagnosticLog.redact("api_key=sk-abcdefghijklmnop")
        assertFalse(result.contains("sk-abcdefghijklmnop"))
    }
    @Test
    fun redactsStandaloneAwsAccessKeyIds() {
        val aws = "AKIA" + "ABCDEFGHIJKLMNOP"
        val temporaryAws = "ASIA" + "ABCDEFGHIJKLMNOP"
        val result = DiagnosticLog.redact("$aws $temporaryAws")

        assertFalse(result.contains(aws))
        assertFalse(result.contains(temporaryAws))
        assertTrue(result.contains("[REDACTED_AWS_KEY]"))
    }

    @Test
    fun redactsStandaloneGoogleApiKey() {
        val key = "AIza" + "A".repeat(35)
        val result = DiagnosticLog.redact(key)

        assertFalse(result.contains(key))
        assertTrue(result.contains("[REDACTED_GOOGLE_API_KEY]"))
    }

    @Test
    fun redactsStandaloneSlackToken() {
        val token = "xox" + "b-" + "A".repeat(40)
        val result = DiagnosticLog.redact(token)

        assertFalse(result.contains(token))
        assertTrue(result.contains("[REDACTED_SLACK_TOKEN]"))
    }

    @Test
    fun redactsJwtWithoutCredentialAssignment() {
        val token = "eyJ" + "A".repeat(12) + "." + "B".repeat(12) + "." + "C".repeat(12)
        val result = DiagnosticLog.redact(token)

        assertFalse(result.contains(token))
        assertTrue(result.contains("[REDACTED_JWT]"))
    }

    @Test
    fun redactsPemAndPgpPrivateKeyBlocks() {
        val pemBegin = "-----" + "BEGIN RSA PRIVATE KEY" + "-----"
        val pemEnd = "-----" + "END RSA PRIVATE KEY" + "-----"
        val pgpBegin = "-----" + "BEGIN PGP PRIVATE KEY BLOCK" + "-----"
        val pgpEnd = "-----" + "END PGP PRIVATE KEY BLOCK" + "-----"
        val pem = "$pemBegin\nrsa-private-key-material\n$pemEnd"
        val pgp = "$pgpBegin\npgp-private-key-material\n$pgpEnd"
        val result = DiagnosticLog.redact("$pem\n$pgp")

        assertFalse(result.contains("rsa-private-key-material"))
        assertFalse(result.contains("pgp-private-key-material"))
        assertEquals(2, Regex("\\[REDACTED_PRIVATE_KEY\\]").findAll(result).count())
    }

    @Test
    fun leavesOrdinaryTextAndNearMissCredentialPatternsUntouched() {
        val input = "model=gpt-4 AKIAABCDEFGHIJKLMNOPX xoxb-short"
        assertEquals(input, DiagnosticLog.redact(input))
    }

    @Test
    fun redactsAssignedPrivateKeyBlocksBeforeSingleLineAssignmentPatterns() {
        val begin = "-----" + "BEGIN RSA PRIVATE KEY" + "-----"
        val end = "-----" + "END RSA PRIVATE KEY" + "-----"
        val body = "synthetic-assigned-private-key-body"
        val input = "private_key=" + begin + "\n" + body + "\n" + end
        val result = DiagnosticLog.redact(input)

        assertFalse(result.contains(body))
        assertEquals("private_key=[REDACTED_PRIVATE_KEY]", result)
        assertEquals(result, DiagnosticLog.redact(result))
    }

    @Test
    fun sanitizesMultilinePrivateKeyBlocksInLegacyStoredLogs() {
        val begin = "-----" + "BEGIN PGP PRIVATE KEY BLOCK" + "-----"
        val end = "-----" + "END PGP PRIVATE KEY BLOCK" + "-----"
        val body = "synthetic-legacy-private-key-body"
        val legacy = "[ERROR] " + begin + "\n" + body + "\n" + end + "\n[INFO] healthy"
        val result = DiagnosticLog.sanitizeStoredLines(legacy)

        assertFalse(result.contains(body))
        assertTrue(result.contains("[REDACTED_PRIVATE_KEY]"))
        assertTrue(result.contains("[INFO] healthy"))
    }

    @Test
    fun redactsQuotedJsonCredentialValuesAndPreservesNonSecretFields() {
        val input = """{"access_token":"json-access-secret","password":"a password with spaces","x-api-key":"json-api-secret","model":"gpt-4"}"""
        val result = DiagnosticLog.redact(input)

        assertFalse(result.contains("json-access-secret"))
        assertFalse(result.contains("a password with spaces"))
        assertFalse(result.contains("json-api-secret"))
        assertTrue(result.contains("\"model\":\"gpt-4\""))
    }

    @Test
    fun redactsEscapedQuotesInsideJsonSecrets() {
        val result = DiagnosticLog.redact("""{"client_secret":"part-one\"part-two"}""")

        assertFalse(result.contains("part-one"))
        assertFalse(result.contains("part-two"))
    }

    @Test
    fun redactsJsonAuthorizationAndBasicAuthorizationHeaders() {
        val json = DiagnosticLog.redact("""{"authorization":"Bearer json-bearer-secret"}""")
        val header = DiagnosticLog.redact("Authorization: Basic username:password-secret")

        assertFalse(json.contains("json-bearer-secret"))
        assertFalse(header.contains("username:password-secret"))
        assertTrue(header.contains("[REDACTED]"))
    }

    @Test
    fun redactsSingleQuotedAndCookieAssignments() {
        val result = DiagnosticLog.redact("password='single quote secret' cookie=session-cookie-secret")

        assertFalse(result.contains("single quote secret"))
        assertFalse(result.contains("session-cookie-secret"))
    }

    @Test
    fun redactsEntireCookieHeadersIncludingAttributes() {
        val result = DiagnosticLog.redact("Set-Cookie: session=cookie-header-secret; Path=/; HttpOnly")

        assertFalse(result.contains("cookie-header-secret"))
        assertFalse(result.contains("Path=/"))
        assertTrue(result.contains("[REDACTED]"))
    }

    @Test
    fun sanitizesLegacyPersistedLinesBeforeTheyAreReadOrRetained() {
        val legacy = """[ERROR] {"access_token":"legacy-access-secret"}
[ERROR] Set-Cookie: session=legacy-cookie-secret; Path=/; HttpOnly"""
        val result = DiagnosticLog.sanitizeStoredLines(legacy)

        assertFalse(result.contains("legacy-access-secret"))
        assertFalse(result.contains("legacy-cookie-secret"))
        assertFalse(result.contains("Path=/"))
        assertTrue(result.contains("[REDACTED]"))
        assertEquals(2, result.lines().size)
    }

}
