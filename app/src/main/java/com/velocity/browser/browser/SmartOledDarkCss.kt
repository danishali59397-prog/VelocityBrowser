package com.velocity.browser.browser

/**
 * Lightweight smart OLED dark-mode CSS injector that darkens bright websites without inverting
 * images, videos, canvas, SVG icons, or embedded media iframes.
 */
object SmartOledDarkCss {

    fun buildInjectScript(enabled: Boolean): String {
        if (!enabled) {
            return """
                (function() {
                  var el = document.getElementById('velocity-oled-dark');
                  if (el) el.remove();
                })();
            """.trimIndent()
        }
        return """
            (function() {
              try {
                if (document.getElementById('velocity-oled-dark')) return;
                var style = document.createElement('style');
                style.id = 'velocity-oled-dark';
                style.textContent = [
                  'html { background-color: #070A10 !important; color-scheme: dark !important; }',
                  'body, main, article, section, header, nav, footer, aside, div, form, table, tr, td, th, ul, li {',
                  '  background-color: #070A10 !important; color: #E2E8F0 !important; border-color: #1F2B3F !important;',
                  '}',
                  'a, a * { color: #38BDF8 !important; }',
                  'input, textarea, select, button { background-color: #0F1623 !important; color: #F2F6FC !important; border-color: #25344E !important; }',
                  'pre, code { background-color: #0F1623 !important; color: #E2E8F0 !important; }',
                  'img, video, picture, canvas, svg, iframe, [role="img"], [style*="background-image"] {',
                  '  filter: none !important; background-color: transparent !important;',
                  '}'
                ].join('\n');
                (document.head || document.documentElement).appendChild(style);
              } catch(e) {}
            })();
        """.trimIndent()
    }
}
