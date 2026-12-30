package fr.bajou.core.choose

import fr.bajou.core.testing.Pictures
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class PeopleTest {
    private fun faces(name: String) = detector.faces(picture(name).pixels())

    /** The horizontal places a person was seen at. */
    private val Person.places get() = faces.filterNotNull().map { it.box.center.x }
    private val Person.spread get() = places.max() - places.min()

    @Test fun oneFaceIsTheSamePersonWhereverItIs() {
        val people = people(Pictures.solo.map(::faces))
        assertEquals(1, people.size)
        assertEquals(5, people.single().faces.filterNotNull().size)
        assertTrue(people.single().changes)
    }

    @Test fun followsEachMemberOfAFamily() {
        val people = people(Pictures.family.map(::faces))
        assertEquals(3, people.size)
        assertTrue(people.all { it.changes })
        for (person in people) assertTrue("${person.places}", person.spread < 0.06f)
    }

    @Test fun foldsTheFacesThatDoNotChange() {
        val people = people(Pictures.group.map(::faces))
        assertEquals(10, people.size)
        for (person in people) assertTrue("${person.places}", person.spread < 0.06f)
        val front = people.filter { p -> p.faces.filterNotNull().first().box.center.let { it.y > 0.45f && it.x < 0.6f } }
        assertEquals(3, front.size)
        assertTrue("the three who change are shown", front.all { it.changes })
        assertTrue("most others are folded", people.count { !it.changes } >= 6)
    }

    @Test fun followsAGroupWhenThePhoneMoves() {
        val before = faces("big-0")
        // More than the gap between two neighbours: the closest face is then the wrong person.
        val after = detector.faces(picture("big-0").moved(dx = 0.11, zoom = 0.94).pixels())
        val people = people(listOf(before, after)).filter { it.faces.none { face -> face == null } }
        assertTrue("${people.map { it.places }} among ${after.map { it.box.center.x }}", people.size >= 8)
        for (person in people) {
            val (a, b) = person.places
            assertEquals("${person.places}", 0.5f + (a - 0.5f) * 0.94f + 0.11f, b, 0.03f)
        }
        val changes = people.map { it.faces[0]!!.portrait.changeFrom(it.faces[1]!!.portrait) }
        assertTrue("$changes", people.count { !it.changes } >= people.size - 1)
    }

    @Test fun someoneSeenOnceInManyPhotosIsLeftOut() {
        val everyone = faces("fam-0")
        assertEquals(2, people(listOf(everyone.dropLast(1), everyone, everyone.dropLast(1), everyone.dropLast(1), everyone.dropLast(1))).size)
    }

    @Test fun aHiddenFaceIsShownWhereItShouldBe() {
        val everyone = faces("fam-0")
        val moved = detector.faces(picture("fam-0").moved(dx = 0.04, zoom = 0.96).pixels())
        val person = people(listOf(everyone, moved.filterIndexed { i, _ -> i != 1 })).single { it.faces[1] == null }
        val expected = moved[1].closeUp
        assertEquals(expected.center.x, person.closeUps[1]!!.center.x, 0.03f)
        assertEquals(expected.center.y, person.closeUps[1]!!.center.y, 0.03f)
        assertTrue(person.changes)
    }

    @Test fun noFaceMeansNoPerson() {
        assertEquals(emptyList<Person>(), people(listOf(emptyList(), emptyList())))
        assertEquals(emptyList<Person>(), people(emptyList()))
    }

    @Test fun aFaceNotFoundCountsAsAChange() {
        val face = faces("solo-open")
        val person = people(listOf(face, emptyList(), face)).single()
        assertNull(person.faces[1])
        assertNull("nobody around to guess from", person.closeUps[1])
        assertTrue(person.changes)
    }

    private companion object { val detector = FaceDetector() }
}
