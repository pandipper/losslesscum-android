package com.tazztone.losslesscut.ui

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SubtitleCat lookups need INTERNET. Dependency AARs may contribute network permissions
 * via manifest merge; ACCESS_NETWORK_STATE is not needed and must stay stripped.
 */
class ManifestPermissionTest {

    @Test
    fun testInternetGrantedAndNetworkStateStripped() {
        val manifest = File("src/main/AndroidManifest.xml")
        require(manifest.exists()) { "expected :app module working dir" }
        val text = manifest.readText()
        val internetGranted = text.lines().any { line ->
            line.contains("uses-permission") &&
                line.contains("android.permission.INTERNET") &&
                !line.contains("tools:node=\"remove\"")
        }
        assertTrue("INTERNET must be granted", internetGranted)

        val networkStateGranted = text.lines().any { line ->
            line.contains("uses-permission") &&
                line.contains("android.permission.ACCESS_NETWORK_STATE") &&
                !line.contains("tools:node=\"remove\"")
        }
        assertTrue("no granted ACCESS_NETWORK_STATE declaration allowed", !networkStateGranted)

        // ACCESS_NETWORK_STATE is contributed by a dependency AAR, so the
        // strip marker must stay.
        assertTrue(
            "android.permission.ACCESS_NETWORK_STATE must carry tools:node=\"remove\"",
            text.lines().any { line ->
                line.contains("uses-permission") &&
                    line.contains("android.permission.ACCESS_NETWORK_STATE") &&
                    line.contains("tools:node=\"remove\"")
            }
        )
    }
}
