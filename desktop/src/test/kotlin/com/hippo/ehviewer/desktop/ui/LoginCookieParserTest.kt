package com.hippo.ehviewer.desktop.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginCookieParserTest {

    @Test
    fun parsesHeaderAndColonFormats() {
        val values = parseCookieInput(
            "Cookie: ipb_member_id=12345; ipb_pass_hash=abcdef; igneous=xyz; other=ignored",
        )
        assertEquals("12345", values["ipb_member_id"])
        assertEquals("abcdef", values["ipb_pass_hash"])
        assertEquals("xyz", values["igneous"])
        assertTrue(!values.containsKey("other"))
    }

    @Test
    fun parsesNewlineColonFormat() {
        val values = parseCookieInput("ipb_member_id: 42\nipb_pass_hash: hash\n")
        assertEquals("42", values["ipb_member_id"])
        assertEquals("hash", values["ipb_pass_hash"])
    }

    @Test
    fun ignoresMissingValues() {
        assertTrue(parseCookieInput("ipb_member_id=; igneous=; garbage").isEmpty())
    }
}
