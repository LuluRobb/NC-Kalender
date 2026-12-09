package de.lulurobb.nckalender.remote

import de.lulurobb.nckalender.remote.github.GitHubHostPolicy
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.HostPolicy
import de.lulurobb.nckalender.remote.xml.DavNs
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import java.net.InetAddress
import java.net.Socket
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509ExtendedKeyManager
import kotlin.test.assertIs
import kotlin.test.fail

/**
 * Throw-away TLS identities for the local mock servers, made in memory with okhttp-tls (test only, no key material on
 * disk). The tests need HTTPS because the clients refuse everything else (SE-01); nothing here is a real certificate.
 *
 * - [valid]: certificate for localhost and the loopback address.
 * - [wrongHost]: certificate for another host name only (host name verification must fail).
 * - [expired]: certificate for localhost whose validity ended yesterday.
 *
 * The trusting client trusts all three as trust anchors, so that exactly the property under test (host name, validity)
 * is what fails. The default client trusts none of them.
 */
internal object TestTls {

    private const val ALIAS = "test"

    /**
     * Server side of an identity. A custom key manager hands out the certificate whatever its validity: the JDK's own
     * key manager would silently skip an expired certificate and the handshake would never get to the client's check.
     */
    class Identity(val held: HeldCertificate) {
        val serverSocketFactory: SSLSocketFactory by lazy {
            val keyManager = object : X509ExtendedKeyManager() {
                override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?) = ALIAS
                override fun chooseEngineServerAlias(keyType: String?, issuers: Array<out Principal>?, engine: SSLEngine?) = ALIAS
                override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(ALIAS)
                override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? = null
                override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?): String? = null
                override fun getCertificateChain(alias: String?): Array<X509Certificate> = arrayOf(held.certificate)
                override fun getPrivateKey(alias: String?): PrivateKey = held.keyPair.private
            }
            SSLContext.getInstance("TLS").apply { init(arrayOf(keyManager), null, null) }.socketFactory
        }
    }

    val valid = Identity(
        HeldCertificate.Builder().commonName("localhost").addSubjectAlternativeName("localhost").addSubjectAlternativeName("127.0.0.1").build(),
    )

    val wrongHost = Identity(
        HeldCertificate.Builder().commonName("other.example.org").addSubjectAlternativeName("other.example.org").build(),
    )

    /**
     * The JDK does not check the validity period of a trust anchor itself, so the expired certificate is a leaf that a
     * (valid) test CA has signed; the client trusts the CA.
     */
    private val authority: HeldCertificate = HeldCertificate.Builder().certificateAuthority(0).commonName("test-ca").build()

    val expired = Identity(
        HeldCertificate.Builder()
            .commonName("localhost")
            .addSubjectAlternativeName("localhost")
            .addSubjectAlternativeName("127.0.0.1")
            .validityInterval(
                Instant.now().minus(Duration.ofDays(30)).toEpochMilli(),
                Instant.now().minus(Duration.ofDays(1)).toEpochMilli(),
            )
            .signedBy(authority)
            .build(),
    )


    private val clientCertificates: HandshakeCertificates by lazy {
        HandshakeCertificates.Builder()
            .addTrustedCertificate(valid.held.certificate)
            .addTrustedCertificate(wrongHost.held.certificate)
            .addTrustedCertificate(authority.certificate)
            .build()
    }

    /** An OkHttp client that trusts the test certificates, to be used as the base of a factory. */
    fun trustingClient(): OkHttpClient =
        OkHttpClient.Builder().sslSocketFactory(clientCertificates.sslSocketFactory(), clientCertificates.trustManager).build()
}

/** Loads a resource of `src/test/resources/dav` and fills in the namespace and token placeholders (see [DavNs]). */
internal object TestXml {
    private const val SCHEME = "http"
    private const val SEP = "://"

    fun load(name: String): String {
        val text = TestXml::class.java.getResourceAsStream("/dav/$name")?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: fail("missing test resource $name")
        return text
            .replace("{{SABRE}}", DavNs.SABRE)
            .replace("{{CS}}", DavNs.CS)
            .replace("{{NC}}", DavNs.NC)
            .replace("{{OC}}", DavNs.OC)
            .replace("{{IC}}", DavNs.IC)
            .replace("{{SYNC}}", SYNC_PREFIX)
    }

    /** Prefix of the sync tokens that sabre/dav sends (`<prefix><number>`). */
    const val SYNC_PREFIX = SCHEME + SEP + "sabre.io/ns/sync/"
}

/**
 * A local mock server. Over HTTPS with the test certificate unless [tls] is false (only used to prove that the
 * clients refuse cleartext). The address is built at run time from the server's port.
 *
 * [url] and [base] use the host name `localhost`, [aliasBase] reaches the same server by the loopback IP, which the
 * clients treat as another host.
 */
internal class TestServer(private val tls: Boolean = true, identity: TestTls.Identity = TestTls.valid) : AutoCloseable {

    val server = MockWebServer()

    init {
        if (tls) server.useHttps(identity.serverSocketFactory)
        server.protocols = listOf(Protocol.HTTP_1_1)
        server.start(InetAddress.getByName("127.0.0.1"), 0)
    }

    fun url(path: String = "/", host: String = "localhost"): HttpUrl =
        HttpUrl.Builder().scheme(if (tls) "https" else "http").host(host).port(server.port).encodedPath(path.ifEmpty { "/" }).build()

    /** Address without trailing slash, with an optional sub path such as `/nextcloud`. */
    fun base(subPath: String = ""): String = url(subPath).toString().trimEnd('/')

    fun aliasBase(subPath: String = ""): String = url(subPath, host = "127.0.0.1").toString().trimEnd('/')

    val requestCount: Int get() = server.requestCount

    fun enqueue(code: Int = 200, body: String = "", vararg headers: Pair<String, String>) {
        val builder = MockResponse.Builder().code(code).body(body)
        headers.forEach { (name, value) -> builder.addHeader(name, value) }
        server.enqueue(builder.build())
    }

    fun enqueue(response: MockResponse) = server.enqueue(response)

    fun takeRequest(): RecordedRequest =
        server.takeRequest(5, TimeUnit.SECONDS) ?: fail("no request arrived at the mock server")

    override fun close() = server.close()
}

/** Factory whose clients trust the test certificate. [githubApi] and [githubHosts] point the GitHub client at a mock. */
internal fun testFactory(
    userAgent: String = "NC Kalender/test (Android 15; Test)",
    githubApi: HttpUrl = "https://api.github.com/".toHttpUrl(),
    githubHosts: HostPolicy = GitHubHostPolicy,
    now: () -> Instant = Instant::now,
): RemoteApiFactory = RemoteApiFactory(TestTls.trustingClient(), userAgent, githubApi, githubHosts, now)

/** The value of a successful result, or a test failure that names the failure class (never any content). */
internal fun <T> DavResult<T>.okValue(): T {
    if (this is DavResult.Failed) fail("expected Ok but got Failed: $failure")
    assertIs<DavResult.Ok<T>>(this)
    return value
}

/** Marker text that stands for a secret in the tests. Real tokens look different; this one is easy to search for. */
internal const val SECRET = "s3cr3t-marker-7731"

/** The request body as text (empty when there was none). */
internal val RecordedRequest.bodyText: String get() = body?.utf8().orEmpty()
