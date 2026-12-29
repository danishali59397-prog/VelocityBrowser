package com.velocity.browser.browser

import androidx.compose.runtime.Immutable
import com.velocity.browser.adblock.AdBlocker
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

@Immutable
data class UserScriptItem(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val domainPattern: String,
    val jsCode: String,
    val enabled: Boolean = true
)

/**
 * Lightweight, zero-dependency Userscript Manager using org.json.
 * Matches custom JS snippets by domain pattern (or "*" for all sites) for document-end injection.
 */
object UserScriptManager {

    fun matchingScriptsForUrl(url: String?, scripts: List<UserScriptItem>): List<UserScriptItem> {
        if (url.isNullOrBlank() || scripts.isEmpty()) return emptyList()
        val host = AdBlocker.extractHost(url) ?: return emptyList()
        return scripts.filter { script ->
            if (!script.enabled || script.jsCode.isBlank()) return@filter false
            val pattern = script.domainPattern.trim().lowercase().removePrefix("*.")
            pattern == "*" || pattern.isEmpty() || host == pattern || host.endsWith(".$pattern")
        }
    }

    fun wrapScriptForInjection(script: UserScriptItem): String {
        val safeCode = script.jsCode.trim()
        return "(function(){try{\n$safeCode\n}catch(e){}})();"
    }

    fun serialize(scripts: List<UserScriptItem>): String {
        val arr = JSONArray()
        scripts.forEach { s ->
            arr.put(
                JSONObject()
                    .put("id", s.id)
                    .put("name", s.name)
                    .put("domain", s.domainPattern)
                    .put("js", s.jsCode)
                    .put("enabled", s.enabled)
            )
        }
        return arr.toString()
    }

    fun parse(raw: String?): List<UserScriptItem> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val list = mutableListOf<UserScriptItem>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.optString("name").trim()
                val domain = o.optString("domain").trim().ifBlank { "*" }
                val js = o.optString("js")
                if (name.isNotEmpty() && js.isNotBlank()) {
                    list.add(
                        UserScriptItem(
                            id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                            name = name,
                            domainPattern = domain,
                            jsCode = js,
                            enabled = o.optBoolean("enabled", true)
                        )
                    )
                }
            }
            list
        }.getOrDefault(emptyList())
    }
}
