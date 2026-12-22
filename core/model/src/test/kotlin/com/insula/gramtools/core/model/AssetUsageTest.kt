package com.insula.gramtools.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class AssetUsageTest {
    @Test
    fun findsImagesInGroupsAndBackground() {
        val p = fullFixtureProject() // a photo (a1) and what it was cut from, a video layer (v1), music (m1) and a recording (r1)
        assertEquals(setOf("a1", "whole-1", "v1", "m1", "r1"), p.usedAssetIds())
        val withBg = p.copy(background = Fill.ImageFill("bg"))
        assertEquals(setOf("a1", "whole-1", "v1", "m1", "r1", "bg"), withBg.usedAssetIds())
    }

    @Test
    fun prunesOnlyUnusedEntries() {
        val p = fullFixtureProject()
        assertSame(p, p.withUsedAssetsOnly())
        val extra = p.copy(assets = p.assets + ("old" to Asset("old", AssetType.IMAGE, "old.jpg", "old", 1, 1)))
        assertEquals(setOf("a1", "v1", "m1", "r1"), extra.withUsedAssetsOnly().assets.keys)
    }
}
