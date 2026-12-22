package com.hippo.ehviewer.desktop.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import com.sun.nio.file.ExtendedOpenOption
import java.nio.file.StandardOpenOption
import java.io.IOException
import java.io.File
import java.net.URLClassLoader
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import org.junit.Test
import java.nio.file.Files

class PropertiesKeyValueStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun processDeathBeforeRenameLeavesReadableSettings() {
        val file = tmp.root.toPath().resolve("settings.properties")
        PropertiesKeyValueStore(file).putString("before", "original")
        val loader = javaClass.classLoader
        val classpath = if (loader is URLClassLoader) {
            loader.urLs.joinToString(File.pathSeparator) { File(it.toURI()).path }
        } else System.getProperty("java.class.path")
        val log = tmp.newFile()
        val child = ProcessBuilder(
            Path.of(System.getProperty("java.home"), "bin", "java").toString(),
            "-cp", classpath, InterruptedSettingsWrite::class.java.name, file.toString(),
        ).redirectErrorStream(true).redirectOutput(log).start()
        try {
            assertTrue(child.waitFor(20, TimeUnit.SECONDS))
            assertEquals(log.readText(), 42, child.exitValue())
        } finally {
            if (child.isAlive) child.destroyForcibly().waitFor()
        }
        val store = PropertiesKeyValueStore(file)
        assertEquals("original", store.getString("before", null))
        store.putInt("after", 1)
        assertEquals("original", PropertiesKeyValueStore(file).getString("before", null))
    }

    @Test fun interruptedWriteAndCloseLeaveOldFileAndCleanTemps() {
        val file = tmp.root.toPath().resolve("settings.properties")
        Files.writeString(file, "old=1")
        for (failOnClose in listOf(false, true)) {
            assertThrows(IOException::class.java) {
                writeAtomically(file, open = { path ->
                    object : java.io.FilterOutputStream(Files.newOutputStream(path)) {
                        override fun close() {
                            super.close()
                            if (failOnClose) throw IOException("close failed")
                        }
                    }
                }) {
                    it.write("partial".toByteArray())
                    if (!failOnClose) throw IOException("disk full")
                }
            }
            assertEquals("old=1", Files.readString(file))
            assertEquals(1L, Files.list(file.parent).use { it.count() })
        }
    }

    @Test fun failedReplacementCannotLeakIntoNextWrite() {
        org.junit.Assume.assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        val file = tmp.root.toPath().resolve("settings.properties")
        val store = PropertiesKeyValueStore(file)
        store.putString("key", "old")
        Files.newByteChannel(file, StandardOpenOption.READ, ExtendedOpenOption.NOSHARE_DELETE,
            ExtendedOpenOption.NOSHARE_WRITE).use {
            assertThrows(IOException::class.java) { store.putString("key", "new") }
        }
        assertEquals("old", store.getString("key", null))
        store.putBoolean("another", true)
        assertEquals("old", PropertiesKeyValueStore(file).getString("key", null))
        assertEquals(1L, Files.list(file.parent).use { it.count() })
    }

    @Test
    fun roundTripsAndPersists() {
        val directory = Files.createTempDirectory("ehviewer-settings")
        val file = directory.resolve("settings.properties")

        val store = PropertiesKeyValueStore(file)
        store.putString("gallery_site", "exhentai")
        store.putInt("thumb_resolution", 2)
        store.putLong("last_update", 123456789L)
        store.putBoolean("fix_thumb_url", true)

        val reloaded = PropertiesKeyValueStore(file)
        assertEquals("exhentai", reloaded.getString("gallery_site", null))
        assertEquals(2, reloaded.getInt("thumb_resolution", 0))
        assertEquals(123456789L, reloaded.getLong("last_update", 0L))
        assertTrue(reloaded.getBoolean("fix_thumb_url", false))

        reloaded.remove("fix_thumb_url")
        assertFalse(PropertiesKeyValueStore(file).getBoolean("fix_thumb_url", false))
    }

    @Test
    fun missingKeysFallBackToDefaults() {
        val directory = Files.createTempDirectory("ehviewer-settings")
        val store = PropertiesKeyValueStore(directory.resolve("settings.properties"))
        assertEquals("default", store.getString("nope", "default"))
        assertEquals(7, store.getInt("nope", 7))
        assertNull(store.getString("nope", null))
    }
}

private object InterruptedSettingsWrite {
    @JvmStatic fun main(args: Array<String>) {
        writeAtomically(Path.of(args.single())) {
            it.write("before=partial".toByteArray())
            it.flush()
            Runtime.getRuntime().halt(42)
        }
    }
}
