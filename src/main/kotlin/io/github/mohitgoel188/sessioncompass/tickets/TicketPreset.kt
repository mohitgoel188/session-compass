package io.github.mohitgoel188.sessioncompass.tickets

/** Ready-made ticket schemes; picking one in Settings fills in the editable fields. */
enum class TicketPreset(
    val displayName: String,
    val textPattern: String,
    val branchPattern: String,
    val keyTemplate: String,
    val urlTemplateHint: String,
) {
    JIRA(
        "Jira (ABC-123)",
        """(?<![A-Za-z0-9])([A-Z]{2}[A-Z0-9]{0,8})-(\d{1,6})(?![0-9])""",
        """(?<![A-Z0-9])([A-Z]{2}[A-Z0-9]{0,8})-(\d{1,6})(?![0-9])""",
        "$1-$2",
        "https://your-site.atlassian.net/browse/{key}",
    ),
    LINEAR(
        "Linear (ENG-123)",
        """(?<![A-Za-z0-9])([A-Z]{2}[A-Z0-9]{0,8})-(\d{1,6})(?![0-9])""",
        """(?<![A-Z0-9])([A-Z]{2}[A-Z0-9]{0,8})-(\d{1,6})(?![0-9])""",
        "$1-$2",
        "https://linear.app/your-team/issue/{key}",
    ),
    YOUTRACK(
        "YouTrack (PRJ-123)",
        """(?<![A-Za-z0-9])([A-Z][A-Z0-9]{1,9})-(\d{1,7})(?![0-9])""",
        """(?<![A-Z0-9])([A-Z][A-Z0-9]{1,9})-(\d{1,7})(?![0-9])""",
        "$1-$2",
        "https://your-site.youtrack.cloud/issue/{key}",
    ),
    GITHUB(
        "GitHub / GitLab issues (#123)",
        """(?<![\w&/])#(\d{1,7})\b""",
        """(?:^|[/_-])(\d{1,7})(?=[/_-]|$)""",
        "#$1",
        "https://github.com/owner/repo/issues/{number}",
    ),
    PLAIN("None: plain session browser", "", "", "", ""),
    CUSTOM("Custom", "", "", "$0", ""),
    ;

    fun scheme(allowedPrefixes: Set<String> = emptySet()): TicketScheme =
        TicketScheme(textPattern, branchPattern, keyTemplate, allowedPrefixes)

    companion object {
        fun byName(name: String?): TicketPreset = entries.firstOrNull { it.name == name } ?: JIRA
    }
}

/** Builds the browser link for [key] from a template with `{key}` or `{number}` (digits only). */
fun ticketUrl(template: String, key: String): String? {
    if (template.isBlank()) return null
    val number = key.filter(Char::isDigit)
    return template.replace("{key}", key).replace("{number}", number)
}
