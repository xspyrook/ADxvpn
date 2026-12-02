package com.example.domain.matcher

import java.util.concurrent.atomic.AtomicReference

/**
 * Result of matching a queried domain against active blocklists and custom rules.
 */
data class DomainMatchResult(
    val isBlocked: Boolean,
    val reason: String
)

/**
 * Thread-safe, lock-free reverse-label Trie + HashSet matcher for sub-millisecond DNS filtering.
 *
 * Domains are split by '.' and inserted from right-to-left (TLD -> SLD -> subdomain),
 * allowing exact and subdomain suffix matching in O(labels) time.
 */
class DomainMatcher {

    private class TrieNode {
        val children = HashMap<String, TrieNode>(4)
        var terminalReason: String? = null
    }

    private class Snapshot(
        val allowTrie: TrieNode,
        val customBlockTrie: TrieNode,
        val categoryBlockTrie: TrieNode,
        val totalRulesCount: Int
    )

    private val snapshotRef = AtomicReference(
        Snapshot(
            allowTrie = TrieNode(),
            customBlockTrie = TrieNode(),
            categoryBlockTrie = TrieNode(),
            totalRulesCount = 0
        )
    )

    fun rebuild(
        categoryDomains: List<Pair<String, String>>,
        customAllowDomains: Collection<String>,
        customBlockDomains: Collection<String>
    ) {
        val allowRoot = TrieNode()
        val customBlockRoot = TrieNode()
        val categoryRoot = TrieNode()

        var count = 0
        for (domain in customAllowDomains) {
            val normalized = normalizeDomain(domain)
            if (normalized.isNotEmpty()) {
                insertIntoTrie(allowRoot, normalized, REASON_CUSTOM_ALLOW)
            }
        }
        for (domain in customBlockDomains) {
            val normalized = normalizeDomain(domain)
            if (normalized.isNotEmpty()) {
                insertIntoTrie(customBlockRoot, normalized, REASON_CUSTOM_BLOCK)
                count++
            }
        }
        for ((domain, categoryId) in categoryDomains) {
            val normalized = normalizeDomain(domain)
            if (normalized.isNotEmpty()) {
                insertIntoTrie(categoryRoot, normalized, categoryId)
                count++
            }
        }

        snapshotRef.set(
            Snapshot(
                allowTrie = allowRoot,
                customBlockTrie = customBlockRoot,
                categoryBlockTrie = categoryRoot,
                totalRulesCount = count
            )
        )
    }

    fun match(rawDomain: String): DomainMatchResult {
        val domain = normalizeDomain(rawDomain)
        if (domain.isEmpty()) {
            return DomainMatchResult(isBlocked = false, reason = REASON_ALLOWED)
        }

        val snap = snapshotRef.get()
        val labels = domain.split('.')

        // 1. Whitelist takes highest precedence
        if (findMatchReason(snap.allowTrie, labels) != null) {
            return DomainMatchResult(isBlocked = false, reason = REASON_CUSTOM_ALLOW)
        }

        // 2. Custom blacklist rules
        findMatchReason(snap.customBlockTrie, labels)?.let { reason ->
            return DomainMatchResult(isBlocked = true, reason = reason)
        }

        // 3. Active blocklist categories
        findMatchReason(snap.categoryBlockTrie, labels)?.let { reason ->
            return DomainMatchResult(isBlocked = true, reason = reason)
        }

        return DomainMatchResult(isBlocked = false, reason = REASON_ALLOWED)
    }

    fun activeRuleCount(): Int = snapshotRef.get().totalRulesCount

    private fun insertIntoTrie(root: TrieNode, domain: String, reason: String) {
        var current = root
        val parts = domain.split('.')
        for (i in parts.lastIndex downTo 0) {
            val label = parts[i]
            if (label.isEmpty()) continue
            current = current.children.getOrPut(label) { TrieNode() }
        }
        current.terminalReason = reason
    }

    private fun findMatchReason(root: TrieNode, labels: List<String>): String? {
        var current: TrieNode? = root
        var matchedReason: String? = null
        for (i in labels.lastIndex downTo 0) {
            val label = labels[i]
            if (label.isEmpty()) continue
            current = current?.children?.get(label) ?: break
            if (current.terminalReason != null) {
                matchedReason = current.terminalReason
            }
        }
        return matchedReason
    }

    companion object {
        const val REASON_ALLOWED = "allowed"
        const val REASON_CUSTOM_ALLOW = "custom_allow"
        const val REASON_CUSTOM_BLOCK = "custom_block"

        private val DOMAIN_REGEX =
            Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)+$")

        fun normalizeDomain(input: String): String {
            return input.trim()
                .lowercase()
                .trimEnd('.')
                .removePrefix("*.")
        }

        fun isValidDomain(input: String): Boolean {
            val normalized = normalizeDomain(input)
            return normalized.length in 3..253 && DOMAIN_REGEX.matches(normalized)
        }
    }
}
