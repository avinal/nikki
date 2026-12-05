package com.avinal.memos

import com.avinal.memos.api.MemosApiClient
import com.avinal.memos.db.dao.MemoDao
import com.avinal.memos.db.dao.PendingSyncDao
import com.avinal.memos.db.entity.MemoEntity
import com.avinal.memos.db.entity.PendingSyncEntity
import com.avinal.memos.domain.MemoRepository
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MemoRepositoryResyncTest {

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    private class FakeMemoDao(initial: List<MemoEntity> = emptyList()) : MemoDao {
        val stored = MutableStateFlow(initial)

        override fun observeAll(): Flow<List<MemoEntity>> = stored
        override suspend fun getAll(): List<MemoEntity> = stored.value
        override suspend fun getById(id: String): MemoEntity? = stored.value.firstOrNull { it.id == id }
        override fun observeById(id: String): Flow<MemoEntity?> =
            MutableStateFlow(stored.value.firstOrNull { it.id == id })

        override suspend fun upsert(memo: MemoEntity) {
            stored.value = stored.value.filterNot { it.id == memo.id } + memo
        }

        override suspend fun upsertAll(memos: List<MemoEntity>) {
            val ids = memos.map { it.id }.toSet()
            stored.value = stored.value.filterNot { it.id in ids } + memos
        }

        override suspend fun deleteById(id: String) {
            stored.value = stored.value.filterNot { it.id == id }
        }

        override suspend fun deleteAll() {
            stored.value = emptyList()
        }
    }

    private class FakePendingSyncDao : PendingSyncDao {
        val rows = mutableListOf<PendingSyncEntity>()
        private var nextId = 1L

        override suspend fun insert(entity: PendingSyncEntity): Long {
            val id = nextId++
            rows.add(entity.copy(id = id))
            return id
        }

        override suspend fun getAll(): List<PendingSyncEntity> = rows.toList()

        override fun observeCount(): Flow<Int> = MutableStateFlow(rows.size)

        override suspend fun deleteById(id: Long) {
            rows.removeAll { it.id == id }
        }

        override suspend fun deleteAll() {
            rows.clear()
        }

        override suspend fun findCreateByPayload(payload: String): PendingSyncEntity? =
            rows.firstOrNull { it.action == "CREATE" && it.payload == payload }

        override suspend fun deleteByMemoIdAndAction(memoId: String, action: String) {
            rows.removeAll { it.memoId == memoId && it.action == action }
        }
    }

    private fun memoEntity(id: String, content: String) = MemoEntity(
        id = id,
        uid = "",
        content = content,
        visibility = "PRIVATE",
        pinned = false,
        state = "NORMAL",
        createTime = 1L,
        updateTime = 1L,
        displayTime = 1L,
        creator = "",
        hasTaskList = true,
        hasIncompleteTasks = content.contains("- [ ]"),
        title = "",
        tags = "[]",
        snippet = content.take(200),
        cachedAt = 1L,
    )

    private fun repository(
        engine: MockEngine,
        dao: FakeMemoDao,
        onChanged: () -> Unit,
    ): MemoRepository = MemoRepository(
        apiClient = MemosApiClient(
            httpClient = HttpClient(engine) {
                install(ContentNegotiation) {
                    json(Json { ignoreUnknownKeys = true; encodeDefaults = true })
                }
            },
            baseUrlProvider = { "https://memos.test" },
        ),
        memoDao = dao,
        onContentChanged = onChanged,
    )

    @Test
    fun deleteMemoTriggersResync() = runTest {
        var resyncs = 0
        val dao = FakeMemoDao(listOf(memoEntity("m1", "- [ ] buy milk")))
        val engine = MockEngine { respond("", HttpStatusCode.OK) }

        val result = repository(engine, dao) { resyncs++ }.deleteMemo("m1")

        assertTrue(result is com.avinal.memos.api.ApiResult.Success)
        assertEquals(1, resyncs)
        assertTrue(dao.stored.value.isEmpty())
    }

    @Test
    fun archiveMemoTriggersResync() = runTest {
        var resyncs = 0
        val dao = FakeMemoDao(listOf(memoEntity("m1", "- [ ] buy milk")))
        val engine = MockEngine {
            respond("""{"name":"memos/m1","content":"- [ ] buy milk"}""", HttpStatusCode.OK, jsonHeaders)
        }

        val result = repository(engine, dao) { resyncs++ }.archiveMemo("m1")

        assertTrue(result is com.avinal.memos.api.ApiResult.Success)
        assertEquals(1, resyncs)
        assertTrue(dao.stored.value.isEmpty())
    }

    @Test
    fun offlineUpdateTriggersResync() = runTest {
        var resyncs = 0
        val dao = FakeMemoDao(listOf(memoEntity("m1", "- [ ] buy milk")))
        val engine = MockEngine { throw RuntimeException("offline") }

        val result = repository(engine, dao) { resyncs++ }
            .updateMemo("m1", content = "- [x] buy milk")

        assertTrue(result is com.avinal.memos.api.ApiResult.NetworkError)
        assertEquals(1, resyncs)
        assertEquals("- [x] buy milk", dao.stored.value.first().content)
    }

    @Test
    fun offlineCreateTriggersResync() = runTest {
        var resyncs = 0
        val dao = FakeMemoDao()
        val syncDao = FakePendingSyncDao()
        val engine = MockEngine { throw RuntimeException("offline") }

        val repository = repository(engine, dao) { resyncs++ }
            .also { it.pendingSyncDao = syncDao }
        val result = repository.createMemo("- [ ] write report")

        assertTrue(result is com.avinal.memos.api.ApiResult.NetworkError)
        assertEquals(1, resyncs)
        assertEquals(1, dao.stored.value.size)
        assertEquals(1, syncDao.rows.size)
    }
}
