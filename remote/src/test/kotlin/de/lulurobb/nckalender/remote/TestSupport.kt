package de.lulurobb.nckalender.remote

import de.lulurobb.nckalender.remote.github.GitHubHostPolicy
import de.lulurobb.nckalender.remote.http.DavResult
import de.lulurobb.nckalender.remote.http.HostPolicy
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import java.io.File
import java.net.InetAddress
import java.nio.file.Files
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlin.test.assertIs
import kotlin.test.fail

/**
 * A throw-away TLS identity for the local mock servers. Generated once per test JVM with the JDK's own keytool:
 * a self-signed certificate for localhost and the loopback address, a random store password, files deleted at once.
 * The tests need HTTPS because the clients refuse everything else (SE-01); nothing here is a real certificate.
 */
internal object TestTls {

    class Material(
        val serverSocketFactory: SSLSocketFactory,
        val clientSocketFactory: SSLSocketFactory,
        val trustManager: X509TrustManager,
    )

    val material: Material by lazy { generate() }

    /** An OkHttp client that trusts the test certificate, to be used as the base of a factory. */
    fun trustingClient(): OkHttpClient =
        OkHttpClient.Builder().sslSocketFactory(material.clientSocketFactory, material.trustManager).build()

    private fun generate(): Material {
        val dir = Files.createTempDirectory("nck-tls").toFile()
        try {
            val store = File(dir, "server.p12")
            val password = UUID.randomUUID().toString()
            val bin = File(System.getProperty("java.home"), "bin")
            val keytool = listOf("keytool.exe", "keytool").map { File(bin, it) }.firstOrNull { it.isFile }
                ?: fail("keytool not found in the JDK of the test JVM")
            val process = ProcessBuilder(
                keytool.path, "-genkeypair", "-alias", "test", "-keyalg", "RSA", "-keysize", "2048",
                "-sigalg", "SHA256withRSA", "-validity", "2", "-dname", "CN=localhost",
                "-ext", "SAN=dns:localhost,ip:127.0.0.1", "-storetype", "PKCS12",
                "-keystore", store.path, "-storepass", password, "-keypass", password,
            ).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().readText()
            if (process.waitFor() != 0) fail("keytool failed: $output")

            val keyStore = KeyStore.getInstance("PKCS12").apply { store.inputStream().use { load(it, password.toCharArray()) } }
            val keyManagers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
                .apply { init(keyStore, password.toCharArray()) }.keyManagers
            val serverContext = SSLContext.getInstance("TLS").apply { init(keyManagers, null, null) }

            val trustStore = KeyStore.getInstance("PKCS12").apply {
                load(null, null)
                setCertificateEntry("test", keyStore.getCertificate("test") as X509Certificate)
            }
            val trustManagers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
                .apply { init(trustStore) }.trustManagers
            val trustManager = trustManagers.filterIsInstance<X509TrustManager>().single()
            val clientContext = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustManager), null) }
            return Material(serverContext.socketFactory, clientContext.socketFactory, trustManager)
        } finally {
            dir.deleteRecursively()
        }
    }
}

/**
 * A local mock server. Over HTTPS with the test certificate unless [tls] is false (only used to prove that the
 * clients refuse cleartext). The address is built at run time from the server's port.
 *
 * [url] and [base] use the host name `localhost`, [aliasBase] reaches the same server by the loopback IP, which the
 * clients treat as another host.
 */
internal class TestServer(private val tls: Boolean = true) : AutoCloseable {

    val server = MockWebServer()

    init {
        if (tls) server.useHttps(TestTls.material.serverSocketFactory)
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
