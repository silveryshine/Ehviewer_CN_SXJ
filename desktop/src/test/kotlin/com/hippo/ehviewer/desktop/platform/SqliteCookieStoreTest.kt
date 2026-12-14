package com.hippo.ehviewer.desktop.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class SqliteCookieStoreTest {

    @Test
    fun storesLoadsAndClearsCookies() {
        val file = Files.createTempFile("ehviewer-cookies", ".db")
        val store = SqliteCookieStore(file)
        try {
            store.put("e-hentai.org", "ipb_member_id", "1234567")
            store.put("e-hentai.org", "ipb_pass_hash", "abc")
            store.put("exhentai.org", "igneous", "xyz")

            assertEquals("1234567", store.get("e-hentai.org", "ipb_member_id"))
            assertEquals(2, store.getForDomain("e-hentai.org").size)
            assertEquals(1, store.getForDomain("exhentai.org").size)
            assertNull(store.get("e-hentai.org", "missing"))

            store.put("e-hentai.org", "ipb_pass_hash", "updated")
            assertEquals("updated", store.get("e-hentai.org", "ipb_pass_hash"))

            store.put("e-hentai.org", "ipb_pass_hash", null)
            assertNull(store.get("e-hentai.org", "ipb_pass_hash"))

            store.clear()
            assertTrue(store.getForDomain("e-hentai.org").isEmpty())
        } finally {
            store.close()
        }
    }

    @Test
    fun keepsDomainsSeparated() {
        val file = Files.createTempFile("ehviewer-cookies", ".db")
        val store = SqliteCookieStore(file)
        try {
            store.put("e-hentai.org", "igneous", "one")
            store.put("exhentai.org", "igneous", "two")
            assertEquals("one", store.get("e-hentai.org", "igneous"))
            assertEquals("two", store.get("exhentai.org", "igneous"))
        } finally {
            store.close()
        }
    }
}
