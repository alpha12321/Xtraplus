package com.github.andreyasadchy.xtra.util

import android.content.Context
import android.text.format.Formatter
import com.github.andreyasadchy.xtra.BuildConfig
import com.github.andreyasadchy.xtra.R
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

class UpdateDetails(
    private val version: String,
    private val published: String,
    private val notes: String,
    private val official: Boolean,
) {
    fun message(context: Context, size: Long?, installed: String = BuildConfig.VERSION_NAME): String = with(context) {
        buildString {
            append(getString(R.string.update_versions, installed, version))
            size?.takeIf { it > 0 }?.let { append("\nAPK · " + Formatter.formatFileSize(context, it)) }
            if (published.isNotBlank()) append(" · " + published)
            append("\n" + if (official) "GitHub · alpha12321/Xtraplus" else getString(R.string.custom_update_source))
            append("\n\n" + getString(R.string.update_changes) + "\n")
            append(notes.ifBlank { getString(R.string.no_update_notes) })
        }
    }

    companion object {
        fun from(release: JsonObject, asset: JsonObject, official: Boolean): UpdateDetails {
            fun JsonObject.field(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()
            val file = asset.field("name")
            val version = if (official) Regex("""\d+\.\d+\.\d+""").find(file)?.value.orEmpty()
                else release.field("tag_name").ifBlank { file }.take(60)
            val notes = release.field("body").take(8000).lineSequence()
                .map { it.trim().trimStart('#', ' ').replace("**", "").replace("`", "") }
                .filterNot { it.isBlank() || it.startsWith("Full Changelog", true) ||
                    it.equals("What's Changed", true) || it.startsWith("https://") }
                .map { it.replace(Regex("""\[([^]]+)]\(https?://[^)]+\)"""), "$1")
                    .replace(Regex("""^[-*] +"""), "• ") }
                .joinToString("\n")
            return UpdateDetails(version, release.field("published_at").take(10),
                if (notes.length > 900) notes.take(899) + "…" else notes, official)
        }
    }
}
