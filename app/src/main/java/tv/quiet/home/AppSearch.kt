package tv.quiet.home

import android.content.Intent
import android.speech.RecognizerIntent

data class AppQueryMatch(
    val query: String,
    val launch: TvApp?,
    val shown: List<TvApp>,
)

private val leadingVerb = Regex("""^(?:open|launch|start)\s+""", RegexOption.IGNORE_CASE)
private val trailingPunctuation = Regex("""[.!?]+$""")

/** Words to put in the search field. A leading open/launch/start is dropped. */
fun appSearchText(raw: String): String {
    val stripped = leadingVerb.replace(raw.trim(), "").trim()
    return trailingPunctuation.replace(stripped, "").trim()
}

/**
 * An exact app name launches that app. Anything else is a case-insensitive
 * filter, so "net" lists Netflix instead of guessing.
 */
fun matchAppQuery(raw: String, apps: List<TvApp>): AppQueryMatch {
    val query = appSearchText(raw)
    if (query.isEmpty()) return AppQueryMatch("", null, apps)
    val needle = query.lowercase()
    val shown = apps.filter { it.label.lowercase().contains(needle) }
    val exact = shown.filter { it.label.lowercase() == needle }
    val launch = if (exact.size == 1) exact[0] else null
    return AppQueryMatch(query, launch, shown)
}

fun voiceSearchIntent(prompt: String): Intent {
    return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
    }
}

fun recognizedSpeech(data: Intent?): String? {
    val lines = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS) ?: return null
    return lines.firstOrNull()?.trim()?.ifBlank { null }
}
