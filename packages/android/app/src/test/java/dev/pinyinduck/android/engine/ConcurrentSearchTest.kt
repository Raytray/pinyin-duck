package dev.pinyinduck.android.engine

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** The keyboard searches on a worker while the main thread may search too, on one engine. */
class ConcurrentSearchTest {
    @Test
    fun searchesOnTwoThreadsGiveWhatTheyGiveOneAtATime() {
        val file = File(checkNotNull(System.getProperty("pinyinduck.dictionary")))
        MappedPageSource.open(file).use { source ->
            // A cache of a few pages, so both threads are inserting and evicting all the time.
            val engine = PinyinDuckEngine(BTreeDictionary.open(source, pageCacheBytes = 32 * 1024), bigrams = TestDictionary.bigrams)
            val queries = listOf("shi", "womenyiqi")
            val alone = queries.map { engine.search(it) }

            val threads = Executors.newFixedThreadPool(queries.size)
            try {
                val start = CyclicBarrier(queries.size)
                val runs =
                    queries.indices.map { i ->
                        threads.submit(
                            Callable {
                                start.await()
                                repeat(ROUNDS) { assertEquals(alone[i], engine.search(queries[i])) }
                            },
                        )
                    }
                // A corrupted LinkedHashMap can also loop for ever, so the wait is bounded.
                runs.forEach { it.get(60, TimeUnit.SECONDS) }
            } finally {
                threads.shutdownNow()
            }
        }
    }

    private companion object {
        const val ROUNDS = 500
    }
}
