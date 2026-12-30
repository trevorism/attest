package com.trevorism.service

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.Test

import java.nio.charset.StandardCharsets

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertSame
import static org.junit.jupiter.api.Assertions.assertThrows
import static org.junit.jupiter.api.Assertions.assertTrue

class GoogleSecretManagerTest {

    static final String RESOURCE = "projects/trevorism/secrets/cardano-oracle-mnemonic/versions/latest"

    static class RecordingSecretManager extends GoogleSecretManager {
        final Map<String, String> answers
        final List<String> urls = []
        final List<Map<String, String>> sentHeaders = []

        RecordingSecretManager(Map<String, String> answers) {
            this.answers = answers
        }

        @Override
        protected String fetch(String url, Map<String, String> headers, String what) {
            urls << url
            sentHeaders << headers
            String answer = answers.find { String match, String body -> url.contains(match) }?.value
            if (answer == null) {
                throw new IllegalStateException("Could not read ${what}: nothing stubbed for ${url}")
            }
            return answer
        }
    }

    static String tokenAnswer(String token) {
        return """{"access_token":"${token}","expires_in":3599,"token_type":"Bearer"}"""
    }

    static String secretAnswer(String plaintext) {
        String encoded = Base64.encoder.encodeToString(plaintext.getBytes(StandardCharsets.UTF_8))
        return """{"name":"${RESOURCE}","payload":{"data":"${encoded}","dataCrc32c":"1"}}"""
    }

    static RecordingSecretManager serving(String token, String secret) {
        return new RecordingSecretManager(["metadata.google.internal": tokenAnswer(token),
                                           "secretmanager.googleapis.com": secretAnswer(secret)])
    }

    static HttpServer answering(int status, String body) {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { HttpExchange exchange ->
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8)
            exchange.sendResponseHeaders(status, bytes.length)
            exchange.responseBody.withStream { OutputStream out -> out.write(bytes) }
        }
        server.start()
        return server
    }

    static String urlOf(HttpServer server) {
        return "http://127.0.0.1:${server.address.port}/anything"
    }

    @Test
    void aSecretComesBackDecodedFromTheBase64GoogleWrapsItIn() {
        assertEquals("twelve words that are not really a mnemonic at all",
                serving("ya29.token", "twelve words that are not really a mnemonic at all").read(RESOURCE))
    }

    @Test
    void trailingNewlinesFromWhoeverPastedTheSecretAreNotPartOfIt() {
        assertEquals("a mnemonic", serving("ya29.token", "  a mnemonic\n").read(RESOURCE))
    }

    @Test
    void theTokenIsAskedOfTheMetadataServerBeforeTheSecretIsAskedOfGoogle() {
        RecordingSecretManager secrets = serving("ya29.token", "a mnemonic")
        secrets.read(RESOURCE)

        assertEquals(2, secrets.urls.size())
        assertEquals(GoogleSecretManager.METADATA_TOKEN_URL, secrets.urls[0])
        assertTrue(secrets.urls[1].startsWith(GoogleSecretManager.SECRET_MANAGER_HOST), secrets.urls[1])
    }

    @Test
    void theMetadataServerOnlyAnswersARequestThatIdentifiesItselfAsGoogles() {
        RecordingSecretManager secrets = serving("ya29.token", "a mnemonic")
        secrets.read(RESOURCE)

        assertEquals("Google", secrets.sentHeaders[0]["Metadata-Flavor"])
    }

    @Test
    void theTokenFromTheMetadataServerIsWhatAuthorizesTheSecretRead() {
        RecordingSecretManager secrets = serving("ya29.a-real-looking-token", "a mnemonic")
        secrets.read(RESOURCE)

        assertEquals("Bearer ya29.a-real-looking-token", secrets.sentHeaders[1]["Authorization"])
    }

    @Test
    void theSecretIsReadByItsFullVersionedResourceName() {
        RecordingSecretManager secrets = serving("ya29.token", "a mnemonic")
        secrets.read(RESOURCE)

        assertEquals("${GoogleSecretManager.SECRET_MANAGER_HOST}/${RESOURCE}:access".toString(), secrets.urls[1])
    }

    @Test
    void aVersionThatHoldsNoPayloadIsCalledOutRatherThanDecodedAsEmpty() {
        RecordingSecretManager secrets = new RecordingSecretManager(
                ["metadata.google.internal": tokenAnswer("ya29.token"),
                 "secretmanager.googleapis.com": """{"name":"${RESOURCE}"}"""])

        IllegalStateException thrown = assertThrows(IllegalStateException) { secrets.read(RESOURCE) }
        assertTrue(thrown.message.contains("no payload"), thrown.message)
        assertTrue(thrown.message.contains(RESOURCE), thrown.message)
    }

    @Test
    void aMetadataServerThatReturnsNoTokenIsCalledOutBeforeGoogleIsCalled() {
        RecordingSecretManager secrets = new RecordingSecretManager(
                ["metadata.google.internal": """{"expires_in":3599}""",
                 "secretmanager.googleapis.com": secretAnswer("a mnemonic")])

        IllegalStateException thrown = assertThrows(IllegalStateException) { secrets.read(RESOURCE) }
        assertTrue(thrown.message.contains("no access token"), thrown.message)
        assertEquals(1, secrets.urls.size())
    }

    @Test
    void anAnswerThatIsNotJsonSaysSoInsteadOfFailingSomewhereLaterOn() {
        RecordingSecretManager secrets = new RecordingSecretManager(
                ["metadata.google.internal": "<html>proxy error</html>"])

        IllegalStateException thrown = assertThrows(IllegalStateException) { secrets.read(RESOURCE) }
        assertTrue(thrown.message.contains("not JSON"), thrown.message)
    }

    @Test
    void aRefusedReadSaysWhichPermissionIsMissing() {
        HttpServer server = answering(403, """{"error":{"status":"PERMISSION_DENIED"}}""")
        try {
            IllegalStateException thrown = assertThrows(IllegalStateException) {
                new GoogleSecretManager().fetch(urlOf(server), [:], "the secret")
            }
            assertTrue(thrown.message.contains("403"), thrown.message)
            assertTrue(thrown.message.contains("roles/secretmanager.secretAccessor"), thrown.message)
        } finally {
            server.stop(0)
        }
    }

    @Test
    void aSuccessfulReadHandsBackTheBodyUntouched() {
        HttpServer server = answering(200, """{"access_token":"ya29.token"}""")
        try {
            assertEquals("""{"access_token":"ya29.token"}""",
                    new GoogleSecretManager().fetch(urlOf(server), [:], "a token"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    void offGoogleCloudTheFailureExplainsThatThereIsNoMetadataServerToAsk() {
        IllegalStateException thrown = assertThrows(IllegalStateException) {
            new GoogleSecretManager().fetch("http://127.0.0.1:1/token", ["Metadata-Flavor": "Google"],
                    "an access token from the instance metadata server")
        }
        assertTrue(thrown.message.contains("outside Google Cloud"), thrown.message)
    }

    @Test
    void everyReadSharesOneHttpClientAndItsSelectorThread() {
        GoogleSecretManager manager = new GoogleSecretManager()

        assertSame(manager.client(), manager.client())
    }
}
