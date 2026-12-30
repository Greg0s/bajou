package fr.bajou.core.testing

import java.util.concurrent.ConcurrentHashMap

/** Remembers which threads read it, to check that a whole library is never gone through on the thread that draws the screens. */
class WatchedList<T>(private val content: List<T>) : AbstractList<T>() {
    val readers: MutableSet<Thread> = ConcurrentHashMap.newKeySet()
    override val size get() = content.size.also { readers += Thread.currentThread() }
    override fun get(index: Int) = content[index].also { readers += Thread.currentThread() }
}
