package com.dihcord.app.api

import com.dihcord.app.MiniHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * Screens load messages from the UI thread. Anything that thread does besides waiting holds up drawing, so pages must
 * be read, parsed and merged on other threads.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MessageLoadingTest {
    private val app = RuntimeEnvironment.getApplication()
    private val ui = Executors.newSingleThreadExecutor { Thread(it, "ui") }.asCoroutineDispatcher()
    private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    private val repo = DiscordRepository("token", app, "http://127.0.0.1:${server.localPort}")

    /** What the server answers, newest first like Discord. */
    @Volatile private var newest = page()
    @Volatile private var older = page()

    init {
        thread(isDaemon = true) {
            while (!server.isClosed) runCatching {
                server.accept().use { socket ->
                    val request = MiniHttp.readHead(socket.getInputStream(), 16_384)!!.decodeToString().lines().first()
                    when {
                        "before=" in request -> MiniHttp.respond(socket, 200, older, "application/json")
                        "/messages" in request -> MiniHttp.respond(socket, 200, newest, "application/json")
                        else -> MiniHttp.respond(socket, 404, "{}", "application/json")
                    }
                }
            }
        }
    }

    @After
    fun tearDown() {
        repo.disconnect()
        server.close()
        ui.close()
    }

    private fun page(vararg ids: Int) = ids.joinToString(",", "[", "]") {
        """{"id":"$it","channel_id":"1","content":"hi","timestamp":"2026-01-01T00:00:00+00:00",
            "author":{"id":"9","username":"mira","discriminator":"0"}}"""
    }

    /** Runs [load] on the "ui" thread; returns the threads that published messages meanwhile. */
    private fun publishers(load: suspend DiscordRepository.() -> Unit): List<String> = runBlocking {
        val threads = CopyOnWriteArrayList<String>()
        // Unconfined: the collector runs on whichever thread emits.
        val watching = launch(Dispatchers.Unconfined) { repo.messages.drop(1).collect { threads += Thread.currentThread().name } }
        withContext(ui) { repo.load() }
        watching.cancel()
        threads
    }

    private val shown get() = repo.messages.value["1"].orEmpty().map { it.id }

    @Test
    fun `opening a chat reads the saved and the live page off the UI thread`() {
        val cache = MessageCache(MessageCache.dirFor(app))
        cache.save("1", page(3, 2, 1))
        newest = page(5, 4, 3)

        val threads = publishers { loadMessages("1") }

        assertEquals("the saved copy, then the live page: $threads", 2, threads.size)
        assertTrue("published from $threads", threads.none { it.startsWith("ui") })
        assertEquals(listOf("3", "4", "5"), shown)
        assertEquals("the live page is saved for next time", listOf("3", "4", "5"), cache.load("1")!!.map { it.id })
    }

    @Test
    fun `scrolling back reads the older page off the UI thread`() {
        val held = DiscordMessage.listFromJson(org.json.JSONArray(page(3, 4)))
        repo.seedForTests(DiscordUser("9", "mira", "0", null, null), messages = mapOf("1" to held))
        older = page(2, 1)

        var added = 0
        val threads = publishers { added = loadOlderMessages("1") }

        assertEquals(2, added)
        assertEquals(1, threads.size)
        assertTrue("published from $threads", threads.none { it.startsWith("ui") })
        assertEquals(listOf("1", "2", "3", "4"), shown)
    }
}
