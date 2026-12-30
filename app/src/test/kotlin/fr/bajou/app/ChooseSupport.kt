package fr.bajou.app

import android.graphics.BitmapFactory
import fr.bajou.core.media.MediaItem
import fr.bajou.core.testing.Pictures
import fr.bajou.core.testing.photo
import fr.bajou.data.MediaImages

/** Photos taken a few seconds apart, that show the drawings called [names]. Their ids start at [firstId]. */
class DrawnSeries(firstId: Long, day: String, private val names: List<String>) {
    val photos: List<MediaItem> = names.indices.map { i -> photo(firstId + i, day).let { it.copy(takenAt = it.takenAt.plusSeconds(3L * i)) } }
    fun nameOf(item: MediaItem) = photos.indexOfFirst { it.id == item.id }.takeIf { it >= 0 }?.let(names::get)
}

/** The drawings of [series], and plain colors for any other photo. */
fun picturesOf(vararg series: DrawnSeries) = MediaImages { item, side ->
    val name = series.firstNotNullOfOrNull { it.nameOf(item) }
    if (name == null) drawnImages.load(item, side) else Pictures.bytes(name).let { BitmapFactory.decodeByteArray(it, 0, it.size) }
}
