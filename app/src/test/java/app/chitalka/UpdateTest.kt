// UpdateTest.kt: part of Читалка SD, a player of audiobooks for Android.
// Copyright (C) 2026 Sergey Dayneko (Сергей Дайнеко)
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms under GNU GPL v3 section 7 apply; see license/legal/TRADEMARKS.txt.

package app.chitalka

import org.junit.Assert.*
import org.junit.Test

class UpdateTest {
    @Test fun versions() {
        assertTrue(newer("1.10", "1.9")); assertTrue(newer("2", "1.9")); assertTrue(newer("1.2.1", "1.2"))
        assertFalse(newer("1.2", "1.2")); assertFalse(newer("1.2.0", "1.2")); assertFalse(newer("1.1", "1.2")); assertFalse(newer("", "1.2")); assertFalse(newer("beta", "1.2"))
    }

    @Test fun answer() {
        val sums = """{"name":"SHA256SUMS","size":1,"digest":"sha256:aa","browser_download_url":"https://x/s"}"""
        val apk = """{"name":"Chitalka-SD-1.3.apk","size":7,"digest":"sha256:BB","browser_download_url":"https://x/a"}"""
        assertEquals(Release("1.3", "https://x/a", 7, "bb"), release("""{"tag_name":"v1.3","assets":[$sums,$apk]}"""))
        assertNull(release("""{"tag_name":"v1.3","assets":[$sums]}"""))
        assertNull(release("""{"tag_name":"v1.3","assets":[${apk.replace("\"sha256:BB\"", "null")}]}"""))
        assertNull(release("""{"message":"Not Found"}"""))
    }
}
