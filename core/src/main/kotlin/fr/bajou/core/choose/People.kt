package fr.bajou.core.choose

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/** One person through a series. */
class Person(
    /** One entry per photo, null where the face was not found. */
    val faces: List<Face?>,
    /** Whether this face is worth comparing. When in doubt, it is. */
    val changes: Boolean,
    /**
     * What to show in each photo. Where the face was not found, its place is guessed from the people around it:
     * a face turned away or hidden is precisely what the person wants to see. Null when there is nobody to guess from.
     */
    val closeUps: List<Box?>,
)

/**
 * Follows each person from photo to photo, by place and by look. Nobody is recognized: the same group simply stands
 * in about the same order a few seconds later.
 */
fun people(photos: List<List<Face>>): List<Person> {
    val start = photos.indices.maxByOrNull { photos[it].size } ?: return emptyList()
    val tracks = photos[start].map { face -> arrayOfNulls<Face>(photos.size).also { it[start] = face } }
    // From the fullest photo outwards, so that each photo is compared with its neighbour in time.
    for (step in listOf((start + 1 until photos.size).toList(), (start - 1 downTo 0).toList())) {
        var latest = tracks.map { it[start]!! }
        for (photo in step) {
            val found = follow(latest, photos[photo])
            found.forEachIndexed { track, face -> tracks[track][photo] = face }
            latest = latest.mapIndexed { track, before -> found[track] ?: before }
        }
    }
    // Someone who only passes by in one photo out of many says nothing about which photo to keep.
    val present = tracks.filter { track -> track.count { it != null } >= max(1, (photos.size + 1) / 2) }.map { it.toList() }
    return present.map { track ->
        Person(track, changes(track), track.mapIndexed { photo, face -> face?.closeUp ?: guess(track, present - setOf(track), photo) })
    }
}

/** Where the person of [track] should be in [photo], if they moved like the [others] since the closest photo that shows them. */
private fun guess(track: List<Face?>, others: List<List<Face?>>, photo: Int): Box? {
    for (from in track.indices.filter { track[it] != null }.sortedBy { abs(it - photo) }) {
        val seen = others.mapNotNull { other -> other[from]?.let { a -> other[photo]?.let { b -> a.closeUp to b.closeUp } } }
        if (seen.isEmpty()) continue
        val zoom = seen.map { (a, b) -> b.width / a.width }.average().toFloat()
        val place = track[from]!!.closeUp
        val x = seen.map { (a, b) -> b.center.x + (place.center.x - a.center.x) * zoom }.average().toFloat()
        val y = seen.map { (a, b) -> b.center.y + (place.center.y - a.center.y) * zoom }.average().toFloat()
        val half = place.width * zoom / 2
        // Fully out of the photo: they left the frame.
        return Box(max(0f, x - half), max(0f, y - half), min(1f, x + half), min(1f, y + half)).takeIf { it.width > half && it.height > half }
    }
    return null
}

/** Two photos of an unchanged face differ by less than 0.1, closed eyes by more than 0.2. */
private const val VISIBLE_CHANGE = 0.12f

/** Compared with the first photo and with the previous one: enough to notice a change without comparing every pair. */
private fun changes(faces: List<Face?>): Boolean {
    val portraits = faces.map { (it ?: return true).portrait }
    return (1 until portraits.size).any { i ->
        portraits[i].changeFrom(portraits[0]) > VISIBLE_CHANGE || (i > 1 && portraits[i].changeFrom(portraits[i - 1]) > VISIBLE_CHANGE)
    }
}

/** For each face of [before], the same person in [after], or null. */
private fun follow(before: List<Face>, after: List<Face>): List<Face?> {
    if (after.isEmpty()) return before.map { null }
    if (before.size == 1 && after.size == 1) return after
    // The phone moved between both photos: try every pair as the true one, and keep the move that explains the most faces.
    val likeness = before.map { a -> FloatArray(after.size) { b -> a.portrait.likeness(after[b].portrait) } }
    return before.flatMap { a -> after.map { b -> match(before, after, likeness, a, b) } }.maxBy { it.gain }.faces
}

private class Match(val faces: List<Face?>, val gain: Float)

private fun match(before: List<Face>, after: List<Face>, likeness: List<FloatArray>, from: Face, to: Face): Match {
    val zoom = to.box.height / from.box.height
    if (zoom !in 0.6f..1.7f) return Match(before.map { null }, 0f)
    val costs = before.flatMapIndexed { i, a ->
        after.mapIndexedNotNull { j, b ->
            val x = to.box.center.x + (a.box.center.x - from.box.center.x) * zoom
            val y = to.box.center.y + (a.box.center.y - from.box.center.y) * zoom
            val distance = hypot(b.box.center.x - x, b.box.center.y - y) / b.box.height
            val growth = abs(ln(b.box.height / (a.box.height * zoom)))
            val cost = distance + growth + (1 - likeness[i][j]) / 2
            if (distance < 1 && cost < 1.5f) Triple(i, j, cost) else null
        }
    }.sortedBy { it.third }
    val faces = arrayOfNulls<Face>(before.size)
    val taken = HashSet<Int>()
    var gain = 0f
    for ((i, j, cost) in costs) if (faces[i] == null && taken.add(j)) { faces[i] = after[j]; gain += 1.5f - cost }
    return Match(faces.toList(), gain)
}
