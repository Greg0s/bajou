package fr.bajou.core.choose

import fr.bajou.core.media.MediaItem
import fr.bajou.core.media.MediaKey
import fr.bajou.core.triage.Overview
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest

/** Reads photos to compare them. Everything happens on the device. */
interface PhotoReader {
    /** Prints of the photos that could be read. */
    suspend fun prints(photos: List<MediaItem>): Map<MediaKey, Thumbprint>

    /** Faces of a photo, left to right. Empty when it cannot be read. */
    suspend fun faces(photo: MediaItem): List<Face>

    /** Sees nothing, for tests about something else. */
    object None : PhotoReader {
        override suspend fun prints(photos: List<MediaItem>) = emptyMap<MediaKey, Thumbprint>()
        override suspend fun faces(photo: MediaItem) = emptyList<Face>()
    }
}

/** Series still to choose from, latest first. While [searching], more may come. */
data class SeriesFound(val series: List<Series>, val searching: Boolean)

/** A series, and each person in it. */
class Comparison(val series: Series, val people: List<Person>)

/** Finds near-identical photos among those still to sort. Never touches a file nor a decision. */
class SimilarPhotos(overview: Flow<Overview>, private val reader: PhotoReader) {
    /** What each sitting gave, so that a decision does not start the whole search again. */
    private val known = ConcurrentHashMap<List<MediaKey>, List<Series>>()

    @OptIn(ExperimentalCoroutinesApi::class)
    val found: Flow<SeriesFound> = overview
        .map { now -> sittings(now.lots.flatMap { it.items }) }
        .distinctUntilChanged()
        .transformLatest { sittings ->
            val series = mutableListOf<Series>()
            var emitted = -1
            val context = currentCoroutineContext()
            for (sitting in sittings) {
                val keys = sitting.map { it.key }
                val before = known[keys]
                if (before == null && series.size != emitted) {
                    // Reading takes time: show what is known so far.
                    emit(SeriesFound(series.toList(), searching = true))
                    emitted = series.size
                }
                // The items are looked up again: a file may have changed size since.
                val current = sitting.associateBy { it.key }
                series += before?.map { old -> Series(old.keys.map(current::getValue)) }
                    ?: series(sitting, reader.prints(sitting)) { context.ensureActive() }.also { known[keys] = it }
            }
            emit(SeriesFound(series.toList(), searching = false))
        }.flowOn(Dispatchers.Default)

    suspend fun compare(series: Series): Comparison = coroutineScope {
        val faces = series.photos.map { async(Dispatchers.Default) { reader.faces(it) } }.awaitAll()
        Comparison(series, people(faces))
    }
}
