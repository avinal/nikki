package com.avinal.memos

import com.avinal.memos.api.ApiResult
import com.avinal.memos.api.MemosApiClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class MemosApiRequestTest {

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    private fun clientWith(handler: MockEngine): MemosApiClient =
        MemosApiClient(
            httpClient = HttpClient(handler) {
                install(ContentNegotiation) {
                    json(Json { ignoreUnknownKeys = true; encodeDefaults = true })
                }
            },
            baseUrlProvider = { "https://memos.test" },
        )

    @Test
    fun createMemoShareSendsBareMemoShareBody() = runTest {
        var capturedUrl = ""
        var capturedBody = ""
        val engine = MockEngine { request ->
            capturedUrl = request.url.toString()
            capturedBody = request.body.toByteArray().decodeToString()
            respond("""{"name":"memos/m1/shares/tok"}""", HttpStatusCode.OK, jsonHeaders)
        }

        val result = clientWith(engine).createMemoShare("m1")

        assertEquals("https://memos.test/api/memos/m1/shares", capturedUrl)
        // body maps to the MemoShare message, not a {"memoShare":{}} wrapper
        assertEquals("{}", capturedBody)
        assertEquals("memos/m1/shares/tok", (result as ApiResult.Success).data.name)
    }

    @Test
    fun instanceProfileUsesNewApiPath() = runTest {
        var path = ""
        val engine = MockEngine { request ->
            path = request.url.encodedPath
            respond("""{"version":"26.11.3"}""", HttpStatusCode.OK, jsonHeaders)
        }

        val result = clientWith(engine).getInstanceProfile()

        assertEquals("/api/instance/profile", path)
        assertEquals("26.11.3", (result as ApiResult.Success).data.version)
    }

    @Test
    fun instanceProfileFallsBackToLegacyPathOnGone() = runTest {
        val paths = mutableListOf<String>()
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            paths.add(path)
            if (path == "/api/instance/profile") {
                respond("""{"code":12,"message":"gone"}""", HttpStatusCode.Gone, jsonHeaders)
            } else {
                respond("""{"version":"0.31.0"}""", HttpStatusCode.OK, jsonHeaders)
            }
        }

        val result = clientWith(engine).getInstanceProfile()

        assertEquals(listOf("/api/instance/profile", "/api/v1/instance/profile"), paths)
        assertEquals("0.31.0", (result as ApiResult.Success).data.version)
    }

    @Test
    fun listCommentsReadsCommentsField() = runTest {
        val engine = MockEngine {
            respond(
                """{"comments":[{"name":"memos/c1","content":"hi"}]}""",
                HttpStatusCode.OK,
                jsonHeaders,
            )
        }

        val result = clientWith(engine).listComments("m1")

        assertEquals(1, (result as ApiResult.Success).data.comments.size)
        assertEquals("hi", result.data.comments[0].content)
    }
}
