package com.taskpulse.timer.launch

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import com.taskpulse.timer.data.model.SourceType

/**
 * Converts timer sources and requirement links to launchable intents.
 *
 * Canonical link strings (used in Room and in note frontmatter):
 *  - app            → android-app://com.package.name
 *  - url / deeplink → https://…, obsidian://…, any scheme
 *  - file / note    → content://… (persisted SAF grant)
 *  - phone          → tel:+15551234
 *  - maps           → geo:0,0?q=Encoded+Query
 */
object Targets {
    private const val TAG = "Targets"
    const val APP_SCHEME = "android-app://"

    fun canonical(type: SourceType, value: String): String {
        val v = value.trim()
        if (v.isEmpty()) return ""
        return when (type) {
            SourceType.NONE -> ""
            SourceType.APP -> if (v.startsWith(APP_SCHEME)) v else APP_SCHEME + v
            SourceType.URL -> if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(v)) v else "https://$v"
            SourceType.FILE, SourceType.NOTE -> v
            SourceType.PHONE -> if (v.startsWith("tel:")) v else "tel:" + v.filter { it.isDigit() || it == '+' }
            SourceType.MAPS -> if (v.startsWith("geo:")) v else "geo:0,0?q=" + Uri.encode(v)
        }
    }

    /** Best-effort type inference for links typed or read from notes. */
    fun infer(link: String): Pair<SourceType, String> {
        val l = link.trim()
        return when {
            l.isEmpty() -> SourceType.NONE to ""
            l.startsWith(APP_SCHEME) -> SourceType.APP to l.removePrefix(APP_SCHEME).trimEnd('/')
            l.startsWith("tel:") -> SourceType.PHONE to l.removePrefix("tel:")
            l.startsWith("geo:") -> SourceType.MAPS to l
            l.startsWith("content://") || l.startsWith("file://") -> SourceType.FILE to l
            else -> SourceType.URL to l
        }
    }

    fun intentFor(context: Context, type: SourceType, value: String): Intent? {
        val link = canonical(type, value)
        if (link.isEmpty()) return null
        return intentForLink(context, link)
    }

    fun intentForLink(context: Context, rawLink: String): Intent? {
        val link = rawLink.trim()
        if (link.isEmpty()) return null
        val uri = Uri.parse(link)
        val intent = when {
            link.startsWith(APP_SCHEME) -> {
                val pkg = link.removePrefix(APP_SCHEME).substringBefore('/').trim()
                context.packageManager.getLaunchIntentForPackage(pkg)
                    ?: Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg"))
            }
            uri.scheme == "tel" -> Intent(Intent.ACTION_DIAL, uri)
            uri.scheme == "content" || uri.scheme == "file" -> {
                val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull() ?: "*/*"
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
            uri.scheme.isNullOrEmpty() -> Intent(Intent.ACTION_VIEW, Uri.parse("https://$link"))
            else -> Intent(Intent.ACTION_VIEW, uri)
        }
        return intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** Starts the target; returns false when nothing on the device can handle it. */
    fun launch(context: Context, intent: Intent?): Boolean {
        if (intent == null) return false
        return try {
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "No handler for $intent", e)
            false
        } catch (e: SecurityException) {
            Log.w(TAG, "Not allowed to open $intent", e)
            false
        }
    }

    /** Package that would handle the source, used for "source app opened / closed" triggers. */
    fun resolvePackage(context: Context, type: SourceType, value: String): String? {
        if (type == SourceType.NONE || value.isBlank()) return null
        if (type == SourceType.APP) return canonical(type, value).removePrefix(APP_SCHEME).substringBefore('/')
        val intent = intentFor(context, type, value) ?: return null
        val info = runCatching {
            context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
        }.getOrNull() ?: return null
        val pkg = info.activityInfo?.packageName ?: return null
        // "android" is the disambiguation chooser: no single source app.
        return pkg.takeUnless { it == "android" }
    }

    fun displayLabel(context: Context, type: SourceType, value: String, label: String): String {
        if (label.isNotBlank()) return label
        if (type == SourceType.APP) {
            val pkg = canonical(type, value).removePrefix(APP_SCHEME)
            return runCatching {
                val pm = context.packageManager
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            }.getOrDefault(pkg)
        }
        return when (type) {
            SourceType.MAPS -> Uri.decode(value.substringAfter("q=", value))
            SourceType.FILE, SourceType.NOTE -> Uri.parse(value).lastPathSegment?.substringAfterLast('/') ?: value
            else -> value
        }
    }
}
