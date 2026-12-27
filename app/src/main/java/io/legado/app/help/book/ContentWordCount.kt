package io.legado.app.help.book

import io.legado.app.constant.AppPattern

/**
 * 正文字数统计（只统计正文文字）。
 *
 * 缓存正文里可能内嵌段评/章评气泡、入口图标等 <img> 标签，src 里带有大量模板/评论数据
 * （data:image/svg+xml、内嵌 JSON、点击脚本等），这些都不属于正文，直接按 content.length
 * 统计会让字数异常偏大，也会让「字数异常缩水」校验把正常新正文误判成缩水。
 * 这里在计数前先把这些非正文内容彻底剔除：
 * - HTML/XML 标签（含 <img> 及其引号内的 src 数据）整体剔除；
 * - <script> / <style> / <js> / <svg> 等成对块连同内部内容整块剔除；
 * - 残留的 data: URI、HTML 实体不计入字数；
 * - 空白、零宽字符不计入。
 * 只用于统计显示与校验比较，不修改章节内容本身（正文里的段评入口保持原样）。
 */
object ContentWordCount {

    /** 认作 HTML/XML 标签的标签名（不在表里的 `<xx` 当普通正文，避免误伤比较符号） */
    private val HTML_TAGS = hashSetOf(
        "a", "abbr", "article", "aside", "audio", "b", "big", "blockquote", "body", "br",
        "caption", "center", "cite", "code", "dd", "del", "div", "dl", "dt", "em",
        "figcaption", "figure", "font", "footer", "h1", "h2", "h3", "h4", "h5", "h6",
        "head", "header", "hr", "html", "i", "iframe", "img", "include", "input", "ins",
        "js", "label", "li", "link", "mark", "meta", "nav", "noscript", "ol", "p",
        "pre", "q", "rp", "rt", "ruby", "s", "script", "section", "small", "source",
        "span", "strike", "strong", "style", "sub", "summary", "sup", "svg", "table",
        "tbody", "td", "tfoot", "th", "thead", "title", "tr", "tt", "u", "ul", "use",
        "usehtml", "video", "wbr",
    )

    /** 成对块标签：开标签到闭标签之间的全部内容（脚本/样式/段评模板等）都不计入字数 */
    private val BLOCK_TAGS = hashSetOf("script", "style", "js", "svg", "usehtml")

    /** 残留的内联 data URI（如 data:image/svg+xml;base64,...），不属于正文 */
    private val dataUriRegex =
        Regex("data:[\\w.+-]+/[\\w.+-]+[;,]\\S*", RegexOption.IGNORE_CASE)

    /** HTML 实体（&nbsp; &amp; &#160; 等）不按字母数计入字数 */
    private val htmlEntityRegex =
        Regex("&(?:[a-zA-Z][a-zA-Z0-9]{1,31}|#\\d{1,7}|#[xX][0-9a-fA-F]{1,6});")

    fun count(content: String): Int {
        if (content.isEmpty()) return 0
        return plainText(content).replace(AppPattern.noWordCountRegex, "").length
    }

    /**
     * 剥离非正文内容后剩下的纯正文文字（供对比弹窗预览显示用）：
     * 段评/章评气泡 img、内嵌 svg/json/script、HTML 标签、data: URI、HTML 实体都不显示。
     */
    fun plainText(content: String): String {
        if (content.isEmpty()) return ""
        var plain = stripMarkup(content)
        if (plain.indexOf("data:", ignoreCase = true) >= 0) {
            plain = dataUriRegex.replace(plain, " ")
        }
        if (plain.indexOf('&') >= 0) {
            plain = htmlEntityRegex.replace(plain, " ")
        }
        return plain
    }

    /**
     * 去掉 HTML 标签和成对块内容，返回剩下的正文文本。
     * 引号里的 `>` 不算标签结尾（段评 img 的 src 里常带 JSON/脚本）；没闭合的标签
     * （正文被截断在标签中间）后面的碎片不计入字数。
     */
    private fun stripMarkup(content: String): String {
        val n = content.length
        val sb = StringBuilder(n)
        var i = 0
        while (i < n) {
            val c = content[i]
            if (c != '<') {
                sb.append(c)
                i++
                continue
            }
            // HTML 注释
            if (content.startsWith("<!--", i)) {
                val end = content.indexOf("-->", i + 4)
                i = if (end < 0) n else end + 3
                continue
            }
            var nameStart = i + 1
            if (nameStart < n && content[nameStart] == '/') nameStart++
            var nameEnd = nameStart
            while (nameEnd < n) {
                val ch = content[nameEnd]
                if (ch.isLetterOrDigit() || ch == '-' || ch == ':' || ch == '_') nameEnd++ else break
            }
            val tagName =
                if (nameEnd > nameStart) content.substring(nameStart, nameEnd).lowercase() else ""
            // 标签名后面必须紧跟空白、'/' 或 '>'，否则按正文里的比较符号处理
            // （如正文「x<b」「3<em」不能当成标签把后面的文字吞掉）
            val tagBoundaryOk = nameEnd < n &&
                (content[nameEnd].isWhitespace() || content[nameEnd] == '/' || content[nameEnd] == '>')
            if (tagName.isEmpty() || tagName !in HTML_TAGS || !tagBoundaryOk) {
                sb.append(c)
                i++
                continue
            }
            // 找标签结尾的 '>'：跳过引号里的 '>'，也跳过 src 里 JSON/脚本的大括号内容
            // （书源段评 img 的 src 形如 url,{"js":"if(a>b)..."}，引号和 '>' 都可能出现在属性值里）
            var j = nameEnd
            var quote = '\u0000'
            var braceDepth = 0
            while (j < n) {
                val ch = content[j]
                if (ch == '{') {
                    braceDepth++
                    j++
                    continue
                }
                if (ch == '}') {
                    if (braceDepth > 0) braceDepth--
                    j++
                    continue
                }
                if (braceDepth == 0) {
                    if (quote != '\u0000') {
                        if (ch == quote) quote = '\u0000'
                    } else if (ch == '"' || ch == '\'') {
                        quote = ch
                    } else if (ch == '>') {
                        break
                    }
                }
                j++
            }
            if (j >= n) {
                // 没闭合的标签：后面都是被截断的标签碎片，不再计入字数
                break
            }
            // 自闭合标签（<svg ... />）不往后找闭合标签，避免把后面的正文一起吞掉
            var k = j - 1
            while (k > i && content[k].isWhitespace()) k--
            val selfClosing = k > i && content[k] == '/'
            var next = j + 1
            val isCloseTag = content[i + 1] == '/'
            if (!isCloseTag && !selfClosing && tagName in BLOCK_TAGS) {
                // 成对块标签：整块跳过到闭合标签之后（脚本/样式/SVG 模板里的文字不算正文）
                val closeStart = indexOfIgnoreCase(content, "</$tagName", next)
                if (closeStart >= 0) {
                    val closeEnd = content.indexOf('>', closeStart)
                    next = if (closeEnd >= 0) closeEnd + 1 else n
                }
            }
            i = next
        }
        return sb.toString()
    }

    private fun indexOfIgnoreCase(text: String, needle: String, start: Int): Int {
        val max = text.length - needle.length
        var i = start.coerceAtLeast(0)
        while (i <= max) {
            if (text.regionMatches(i, needle, 0, needle.length, ignoreCase = true)) return i
            i++
        }
        return -1
    }
}
