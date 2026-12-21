package com.phonepe.appandroid.lens.feature.statewatcher

import java.lang.ref.ReferenceQueue
import java.lang.ref.WeakReference

/**
 * Static entry point for recording a Kotlin local variable name.
 *
 * The Lens Gradle plugin rewrites every `@Composable` body so that each local assignment
 * (`var requestCount by remember { … }`, `val ui by vm.state.collectAsState()`, …) calls
 * [tag] with the stored object and its declared name, read from the class file's
 * LocalVariableTable. The State Watcher then labels slot-table values by identity — no app
 * code changes and no naming conventions required.
 */
object ComposeStateNames {
    @Volatile
    internal var target: ComposeStateNameStore? = null

    /** Called from instrumented composables on every recomposition. */
    @JvmStatic
    fun tag(value: Any?, name: String) {
        target?.tag(value, name)
    }
}

internal class ComposeStateNameStore {
    private class Ref(value: Any, val hash: Int, val name: String, queue: ReferenceQueue<Any>) :
        WeakReference<Any>(value, queue)

    private val buckets = HashMap<Int, MutableList<Ref>>()
    private val queue = ReferenceQueue<Any>()

    fun tag(value: Any?, name: String) {
        if (value == null || !isTaggable(value)) return
        val hash = System.identityHashCode(value)
        synchronized(buckets) {
            val list = buckets.getOrPut(hash) { ArrayList(1) }
            for (ref in list) {
                if (ref.get() === value) {
                    if (ref.name == name) return
                    list.remove(ref)
                    break
                }
            }
            list.add(Ref(value, hash, name, queue))
            purge()
        }
    }

    fun nameOf(value: Any?): String? {
        if (value == null) return null
        val hash = System.identityHashCode(value)
        synchronized(buckets) {
            return buckets[hash]?.firstOrNull { it.get() === value }?.name
        }
    }

    private fun purge() {
        while (true) {
            val ref = queue.poll() as? Ref ?: return
            val list = buckets[ref.hash] ?: continue
            list.remove(ref)
            if (list.isEmpty()) buckets.remove(ref.hash)
        }
    }

    private fun isTaggable(value: Any): Boolean =
        value !is String && value !is Number && value !is Boolean && value !is Char &&
            value !is Function<*> && !value.javaClass.isEnum
}

