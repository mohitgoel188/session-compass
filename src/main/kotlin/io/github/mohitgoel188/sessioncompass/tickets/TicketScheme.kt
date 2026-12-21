package io.github.mohitgoel188.sessioncompass.tickets

/**
 * How ticket keys are recognised: in prompts, titles and folder names ([textPattern], case
 * sensitive), and in branch names ([branchPattern], matched against the upper-cased branch).
 * A match becomes a key through [keyTemplate], which may use `$1`, `$2`... group references.
 * An empty [textPattern] turns ticket linking off (plain session browser).
 */
data class TicketScheme(
    val textPattern: String,
    val branchPattern: String,
    val keyTemplate: String,
    val allowedPrefixes: Set<String> = emptySet(),
    val deniedPrefixes: Set<String> = DEFAULT_DENIED_PREFIXES,
) {
    private val textRegex: Regex? = textPattern.takeIf { it.isNotBlank() }?.toRegexOrNull()
    private val branchRegex: Regex? = branchPattern.takeIf { it.isNotBlank() }?.toRegexOrNull()

    val isEnabled: Boolean get() = textRegex != null

    /** Stable fingerprint: cached parses are reused only while the scheme is unchanged. */
    val fingerprint: String
        get() = listOf(textPattern, branchPattern, keyTemplate, allowedPrefixes.sorted(), deniedPrefixes.sorted())
            .joinToString("\u0000").hashCode().toString(16)

    fun keysInText(text: String?): List<String> = find(textRegex, text)

    fun keysInBranch(branch: String?): List<String> = find(branchRegex ?: textRegex, branch?.uppercase())

    private fun find(regex: Regex?, text: String?): List<String> {
        if (regex == null || text.isNullOrEmpty()) return emptyList()
        return regex.findAll(text).map { keyOf(it) }.filter(::accepted).toList()
    }

    private fun keyOf(match: MatchResult): String =
        GROUP_REF.replace(keyTemplate) { ref -> match.groups[ref.groupValues[1].toInt()]?.value.orEmpty() }
            .ifEmpty { match.value }

    private fun accepted(key: String): Boolean {
        val prefix = key.substringBefore('-', "")
        if (prefix.isEmpty()) return true
        if (prefix in deniedPrefixes) return false
        return allowedPrefixes.isEmpty() || prefix in allowedPrefixes
    }

    companion object {
        private val GROUP_REF = Regex("""\$(\d)""")

        /** Prefixes that look like ticket keys but never are (UTF-8, SHA-256, ...). */
        val DEFAULT_DENIED_PREFIXES: Set<String> = setOf(
            "UTF", "SHA", "ISO", "RFC", "CVE", "TLS", "SSL", "HTTP", "PEP", "AES", "RSA", "MD", "GPT",
            "IPV", "DDR", "USB", "COVID", "ES", "AWS", "UTC", "GMT", "IST", "X", "PR",
        )

        private fun String.toRegexOrNull(): Regex? = runCatching { Regex(this) }.getOrNull()
    }
}
