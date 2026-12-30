package fr.bajou.app

import fr.bajou.app.ui.Feature
import fr.bajou.app.ui.HomeRoute
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FeatureTest {
    @Test fun `a tile remembers its last count for the next visit`() = runTest {
        val feature = Feature(R.string.compress, R.drawable.ic_shrink, HomeRoute, flowOf(null, 12L), { "" }) {}
        assertNull(feature.lastLeft)
        feature.left.collect()
        assertEquals(12L, feature.lastLeft)
    }
}
