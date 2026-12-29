package com.velocity.browser.browser

import androidx.compose.runtime.Immutable
import org.json.JSONObject

enum class ReaderTheme(val id: String, val label: String, val bgHex: Long, val textHex: Long, val secondaryHex: Long) {
    OLED("oled", "OLED", 0xFF000000, 0xFFE6EDF3, 0xFF8B949E),
    DARK("dark", "Dark", 0xFF121620, 0xFFE2E8F0, 0xFF94A3B8),
    SEPIA("sepia", "Sepia", 0xFFF4ECD8, 0xFF2B2118, 0xFF6B5844)
}

@Immutable
data class ReaderArticle(
    val title: String,
    val url: String,
    val byline: String,
    val blocks: List<String>
)

/**
 * Extracts clean distraction-free article text via JS and builds offline standalone HTML fallback files.
 */
object ReaderModeExtractor {

    val EXTRACTION_JS: String = """
        (function() {
          try {
            var root = document.querySelector('article') || document.querySelector('main') || document.body;
            var title = (document.querySelector('h1') && document.querySelector('h1').innerText) || document.title || '';
            var metaAuthor = document.querySelector('meta[name="author"]');
            var byline = (metaAuthor && metaAuthor.content) || location.hostname.replace(/^www\./, '');
            var nodes = root.querySelectorAll('h2, h3, p, blockquote, li');
            var blocks = [];
            for (var i = 0; i < nodes.length && blocks.length < 300; i++) {
              var n = nodes[i];
              if (n.closest('nav, footer, header, aside, script, style, .ad, .ads, .advertisement')) continue;
              var t = (n.innerText || '').trim().replace(/\s+/g, ' ');
              if (t.length >= 20) blocks.push(t);
            }
            if (blocks.length === 0) {
              var fallback = (root.innerText || '').split('\n').map(function(s){return s.trim();}).filter(function(s){return s.length >= 20;}).slice(0, 120);
              blocks = fallback;
            }
            return JSON.stringify({ title: title.trim(), url: location.href, byline: byline, blocks: blocks });
          } catch(e) {
            return JSON.stringify({ title: document.title || 'Article', url: location.href, byline: '', blocks: [] });
          }
        })();
    """.trimIndent()

    fun parseEvaluateJsResult(rawJsonResult: String?): ReaderArticle? {
        if (rawJsonResult.isNullOrBlank() || rawJsonResult == "null") return null
        return runCatching {
            // WebView.evaluateJavascript returns a JSON-quoted string
            val unquoted = if (rawJsonResult.startsWith("\"") && rawJsonResult.endsWith("\"")) {
                JSONObject("{\"v\":$rawJsonResult}").getString("v")
            } else {
                rawJsonResult
            }
            val obj = JSONObject(unquoted)
            val arr = obj.optJSONArray("blocks")
            val blocks = mutableListOf<String>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val line = arr.optString(i).trim()
                    if (line.isNotEmpty()) blocks.add(line)
                }
            }
            ReaderArticle(
                title = obj.optString("title", "Article").ifBlank { "Article" },
                url = obj.optString("url", ""),
                byline = obj.optString("byline", ""),
                blocks = blocks
            )
        }.getOrNull()
    }

    fun buildStandaloneHtml(article: ReaderArticle): String {
        fun esc(s: String) = s
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
        val body = article.blocks.joinToString("\n") { "<p>${esc(it)}</p>" }
        return """
            <!doctype html>
            <html lang="en">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width,initial-scale=1">
              <title>${esc(article.title)}</title>
              <style>
                body{background:#070A10;color:#E2E8F0;font-family:sans-serif;line-height:1.65;max-width:720px;margin:0 auto;padding:20px;}
                h1{color:#F2F6FC;font-size:1.6rem;margin-bottom:4px;}
                .meta{color:#00E5FF;font-size:.85rem;margin-bottom:20px;}
                p{margin:0 0 14px;}
              </style>
            </head>
            <body>
              <h1>${esc(article.title)}</h1>
              <div class="meta">${esc(article.byline)} • ${esc(article.url)}</div>
              $body
            </body>
            </html>
        """.trimIndent()
    }
}
