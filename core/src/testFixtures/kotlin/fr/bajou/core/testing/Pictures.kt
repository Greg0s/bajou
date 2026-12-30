package fr.bajou.core.testing

/** Drawn portraits and groups, so that no real face is in the repository. They come from the mock-ups. */
object Pictures {
    /** The same woman: eyes open, closed, tongue out, looking away, laughing. */
    val solo = listOf("open", "closed", "tongue", "away", "laugh").map { "solo-$it" }

    /** Three people in four photos. Each of them changes. */
    val family = List(4) { "fam-$it" }

    /** Ten people in six photos. Only the three on the left of the front row change. */
    val group = List(6) { "big-$it" }

    fun bytes(name: String): ByteArray =
        checkNotNull(Pictures::class.java.getResourceAsStream("/choose/$name.jpg")) { "No picture named $name" }.use { it.readBytes() }
}
