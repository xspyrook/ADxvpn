package com.example

import com.example.data.blocklist.HostsListParser
import com.example.domain.matcher.DomainMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DomainMatcherTest {

    @Test
    fun `trie matches exact and subdomain entries`() {
        val matcher = DomainMatcher()
        matcher.rebuild(
            categoryDomains = listOf(
                "doubleclick.net" to "ads",
                "google-analytics.com" to "trackers"
            ),
            customAllowDomains = emptyList(),
            customBlockDomains = emptyList()
        )

        val exact = matcher.match("doubleclick.net")
        assertTrue(exact.isBlocked)
        assertEquals("ads", exact.reason)

        val subdomain = matcher.match("pubads.g.doubleclick.net.")
        assertTrue(subdomain.isBlocked)
        assertEquals("ads", subdomain.reason)

        val benign = matcher.match("wikipedia.org")
        assertFalse(benign.isBlocked)
    }

    @Test
    fun `whitelist overrides category and custom block rules`() {
        val matcher = DomainMatcher()
        matcher.rebuild(
            categoryDomains = listOf("doubleclick.net" to "ads"),
            customAllowDomains = listOf("safe.doubleclick.net"),
            customBlockDomains = listOf("tracker.example.com")
        )

        val whitelisted = matcher.match("safe.doubleclick.net")
        assertFalse(whitelisted.isBlocked)
        assertEquals(DomainMatcher.REASON_CUSTOM_ALLOW, whitelisted.reason)

        val stillBlockedSibling = matcher.match("ad.doubleclick.net")
        assertTrue(stillBlockedSibling.isBlocked)

        val customBlocked = matcher.match("sub.tracker.example.com")
        assertTrue(customBlocked.isBlocked)
        assertEquals(DomainMatcher.REASON_CUSTOM_BLOCK, customBlocked.reason)
    }

    @Test
    fun `hosts parser extracts hosts, adguard, and plain domains`() {
        val raw = """
            # Comment line
            127.0.0.1 localhost
            0.0.0.0 ads.example.com
            127.0.0.1 track.example.org # inline comment
            ||popup.badnetwork.net^
            @@||allowed.example.com^
            plain-tracker.io
        """.trimIndent()

        val parsed = HostsListParser.parseDomains(raw)
        assertEquals(
            listOf("ads.example.com", "track.example.org", "popup.badnetwork.net", "plain-tracker.io"),
            parsed
        )
    }
}
