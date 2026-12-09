package de.lulurobb.nckalender.remote

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

class RemoteSmokeTest {

    private val server = MockWebServer()

    @BeforeTest
    fun startServer() {
        server.start()
    }

    @AfterTest
    fun stopServer() {
        server.close()
    }

    @Test
    fun `module is wired`() {
        assertEquals("remote", RemoteModule.NAME)
    }

    @Test
    fun `okhttp talks to the mock web server`() {
        server.enqueue(MockResponse.Builder().body("{\"ok\":true}").build())
        val client = OkHttpClient()
        val body = client.newCall(Request.Builder().url(server.url("/status")).build()).execute().use {
            it.body.string()
        }
        assertEquals(setOf("ok"), Json.parseToJsonElement(body).jsonObject.keys)
        assertEquals("/status", server.takeRequest().url.encodedPath)
    }
}
