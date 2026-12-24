package com.spyral.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ManifestTest {
    @Test
    fun spyralNeverAsksToShowNotifications() {
        // Android already shows its own notice for the bar: a second one of Spyral's bothered the user.
        assertFalse(File("src/main/AndroidManifest.xml").readText().contains("POST_NOTIFICATIONS"))
    }

    @Test
    fun androidNeverCopiesSpyralsDataToABackup() {
        // The agreement says uninstalling deletes everything Spyral saved: no Google backup may bring it back.
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android:allowBackup=\"false\""))
    }

    @Test
    fun aNewPhoneDoesNotReceiveSpyralsDataEither() {
        // From Android 12 a phone-to-phone transfer ignores allowBackup: only these rules keep the files out.
        val rules = File("src/main/res/xml/data_extraction_rules.xml").readText()
        for (part in listOf("cloud-backup", "device-transfer")) {
            val section = rules.substringAfter("<$part>", "").substringBefore("</$part>")
            for (domain in listOf("root", "file", "database", "sharedpref", "external")) {
                assertTrue("$part $domain", section.contains("<exclude domain=\"$domain\" path=\".\" />"))
            }
        }
    }
}
