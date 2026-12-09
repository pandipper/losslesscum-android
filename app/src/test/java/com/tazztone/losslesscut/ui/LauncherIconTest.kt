package com.tazztone.losslesscut.ui

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The launcher icon must stay an adaptive icon.
 *
 * Shipping only a square PNG means Android draws a square: the platform applies circle/squircle/
 * rounded-square masks only to icons declared as `<adaptive-icon>`. That was the "rounded corners"
 * requirement, and it is easy to undo by deleting one XML file, so it is pinned here.
 */
class LauncherIconTest {

    private val resDir = File("src/main/res")

    @Test
    fun `an adaptive icon is declared for API 26 plus`() {
        val adaptive = File(resDir, "mipmap-anydpi-v26/ic_launcher.xml")
        assertTrue("mipmap-anydpi-v26/ic_launcher.xml is missing", adaptive.exists())
        val text = adaptive.readText()
        assertTrue("must be an <adaptive-icon>", text.contains("<adaptive-icon"))
        // The layers are child elements, not attributes: <background android:drawable=... />
        assertTrue("must declare a <background> layer", text.contains("<background"))
        assertTrue("must declare a <foreground> layer", text.contains("<foreground"))
    }

    @Test
    fun `the round variant is adaptive too`() {
        val round = File(resDir, "mipmap-anydpi-v26/ic_launcher_round.xml")
        assertTrue("mipmap-anydpi-v26/ic_launcher_round.xml is missing", round.exists())
        assertTrue(round.readText().contains("<adaptive-icon"))
    }

    /** Every drawable the adaptive icon points at must exist, or the icon renders blank. */
    @Test
    fun `adaptive icon layers resolve to existing drawables`() {
        val text = File(resDir, "mipmap-anydpi-v26/ic_launcher.xml").readText()
        val referenced = Regex("@drawable/([A-Za-z0-9_]+)").findAll(text)
            .map { it.groupValues[1] }
            .toSet()
        assertTrue("adaptive icon should reference at least one drawable", referenced.isNotEmpty())
        referenced.forEach { name ->
            val xml = File(resDir, "drawable/$name.xml")
            val png = listOf("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi")
                .any { File(resDir, "drawable-$it/$name.png").exists() }
            assertTrue("missing drawable resource: $name", xml.exists() || png)
        }
    }

    /** A themed (monochrome) layer is required for API 33+ themed icons. */
    @Test
    fun `a monochrome layer is provided`() {
        val text = File(resDir, "mipmap-anydpi-v26/ic_launcher.xml").readText()
        assertTrue("adaptive icon should declare a <monochrome> layer", text.contains("<monochrome"))
        assertTrue(
            "ic_launcher_monochrome must exist as xml or a density png",
            drawableExists("ic_launcher_monochrome")
        )
    }

    /** Resolves a drawable name against both the XML form and the density-specific PNG form. */
    private fun drawableExists(name: String): Boolean {
        if (File(resDir, "drawable/$name.xml").exists()) return true
        return DENSITIES.any { File(resDir, "drawable-$it/$name.png").exists() }
    }

    /** The foreground artwork must be present at every density, or the icon renders blank. */
    @Test
    fun `foreground artwork exists at every density`() {
        DENSITIES.forEach { density ->
            assertTrue(
                "missing drawable-$density/ic_launcher_foreground.png",
                File(resDir, "drawable-$density/ic_launcher_foreground.png").exists()
            )
        }
    }

    private companion object {
        val DENSITIES = listOf("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi")
    }
}
