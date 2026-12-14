package com.vidal.ttmldownloader.lyrics

import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import java.io.StringWriter
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

internal data class Alternative(val roman: Boolean, val lang: String, val key: String, val text: String)

/** Work on download candidates only. Never serialize an open editor document through this class. */
internal class TtmlExtras(private val source: String) {
    companion object {
        private const val APPLE = "http://music.apple.com/lyric-ttml-internal"
        private const val TTM = "http://www.w3.org/ns/ttml#metadata"
        private const val XML = "http://www.w3.org/XML/1998/namespace"
        private const val XMLNS = "http://www.w3.org/2000/xmlns/"
        private const val TT = "http://www.w3.org/ns/ttml"
    }

    private val doc = DocumentBuilderFactory.newInstance().apply {
        require(!source.contains("<!DOCTYPE", true)) { "Unsupported TTML document type" }
        isNamespaceAware = true
        isExpandEntityReferences = false
    }.newDocumentBuilder().parse(InputSource(StringReader(source)))
    private val root = doc.documentElement
    private fun Element.all(tag: String) = getElementsByTagNameNS("*", tag).let { nodes ->
        List(nodes.length) { nodes.item(it) as Element }
    }
    private fun Element.child(tag: String, ns: String = APPLE): Element =
        doc.createElementNS(ns, tag).also { appendChild(it) }

    private val paragraphs = root.all("p")
    private fun key(p: Element) = p.getAttributeNS(APPLE, "key").ifEmpty {
        p.getAttribute("lrc:key").ifEmpty { p.getAttribute("key") }
    }
    private val keyed = paragraphs.filter { key(it).isNotEmpty() }.groupBy(::key)
    private val indices = paragraphs.withIndex().associate { it.value to it.index }
    private data class Entry(val p: Element, val lang: String, val node: Element?, val text: String)
    private var changed = false
    private val groups = mutableMapOf<Pair<Boolean, String>, Element>()

    private fun appleGroup(roman: Boolean, lang: String): Element = groups.getOrPut(roman to lang) {
        val head = root.all("head").firstOrNull() ?: doc.createElementNS(TT, "head").also {
            root.insertBefore(it, root.firstChild)
        }
        val meta = head.all("metadata").firstOrNull() ?: head.child("metadata", TT)
        val apple = meta.all("iTunesMetadata").firstOrNull { it.namespaceURI == APPLE }
            ?: meta.child("iTunesMetadata").apply { setAttributeNS(XMLNS, "xmlns", APPLE) }
        val tag = if (roman) "transliteration" else "translation"
        val list = apple.all(tag + "s").firstOrNull() ?: apple.child(tag + "s")
        list.child(tag).apply {
            if (!roman) setAttribute("type", "subtitle")
            if (lang.isNotEmpty()) setAttributeNS(XML, "xml:lang", lang)
        }
    }

    private val absolute by lazy { TtmlStandard.layout(source) == TtmlStandard.Layout.ABSOLUTE }

    // Timed syllables in the head are relative to the song. In a standard inline span
    // the paragraph and every timed ancestor contribute to the time origin.
    private fun rebase(node: Element, paragraph: Element, inline: Boolean) {
        if (absolute || !node.hasChildNodes()) return
        val origin = generateSequence(paragraph) { it.parentNode as? Element }
            .sumOf { if (it.hasAttribute("begin")) TtmlStandard.secs(it.getAttribute("begin")) else 0.0 }
        if (origin == 0.0) return
        val offset = if (inline) -origin else origin
        for (span in node.all("span")) {
            val ancestors = generateSequence(span.parentNode as? Element) { it.parentNode as? Element }
            if (ancestors.takeWhile { it != node }.any { it.hasAttribute("begin") }) continue
            for (attr in listOf("begin", "end")) if (span.hasAttribute(attr)) {
                val time = TtmlStandard.secs(span.getAttribute(attr)) + offset
                require(time >= -0.0005) { "Localized timing precedes the lyric line" }
                span.setAttribute(attr, TtmlStandard.fmt(time))
            }
        }
    }

    private fun append(e: Entry, roman: Boolean, inline: Boolean) {
        val dest = if (inline) {
            root.setAttributeNS(XMLNS, "xmlns:ttm", TTM)
            e.p.child("span", TT).apply {
                setAttributeNS(TTM, "ttm:role", if (roman) "x-roman" else "x-translation")
                if (e.lang.isNotEmpty()) setAttributeNS(XML, "xml:lang", e.lang)
            }
        } else {
            root.setAttributeNS(XMLNS, "xmlns:itunes", APPLE)
            val id = key(e.p).ifEmpty {
                var candidate = "L${indices.getValue(e.p) + 1}"
                while (candidate in keyed) candidate = "_$candidate"
                candidate
            }
            require((keyed[id]?.size ?: 0) <= 1) { "Duplicate lyric key" }
            e.p.setAttributeNS(APPLE, "itunes:key", id)
            appleGroup(roman, e.lang).child("text").apply { setAttribute("for", id) }
        }
        val node = e.node
        if (node == null) dest.textContent = e.text
        else {
            rebase(node, e.p, inline)
            while (node.firstChild != null) dest.appendChild(node.firstChild)
        }
        changed = true
    }

    private fun entries(roman: Boolean): List<Entry> = buildList {
        val role = if (roman) "x-roman" else "x-translation"
        for (p in paragraphs) for (span in p.all("span")) {
            if (span.getAttributeNS(TTM, "role") == role)
                add(Entry(p, span.getAttributeNS(XML, "lang"), span, span.textContent))
        }
        for (group in root.all(if (roman) "transliteration" else "translation")) {
            for (line in group.all("text")) {
                val p = keyed[line.getAttribute("for")]?.singleOrNull() ?: continue
                add(Entry(p, group.getAttributeNS(XML, "lang"), line, line.textContent))
            }
        }
    }

    private fun remove(node: Element) {
        val parent = node.parentNode
        parent.removeChild(node)
        if (node.localName == "text" && parent is Element && parent.all("text").isEmpty())
            parent.parentNode.removeChild(parent)
        changed = true
    }

    /** Provider keys are scoped to one document. Only transfer between identical, aligned performances. */
    private fun aligned(other: TtmlExtras): Map<Element, Element> {
        val a = LyricsTimeline.fromTtml(source)
        val b = LyricsTimeline.fromTtml(other.source)
        if (a.size != b.size || a.isEmpty()) return emptyMap()
        val result = mutableMapOf<Element, Element>()
        for ((i, line) in a.withIndex()) {
            val alt = b[i]
            if (line.text != alt.text || line.startMs == null || alt.startMs == null ||
                kotlin.math.abs(line.startMs - alt.startMs) > 500L || line.side != alt.side) return emptyMap()
            result[other.paragraphs[alt.paragraph!!]] = paragraphs[line.paragraph!!]
        }
        return result
    }

    fun apply(options: LyricOptions, metadata: List<Alternative> = emptyList(),
              supplement: (() -> TtmlExtras?)? = null): Pair<String, String> {
        val other by lazy { supplement?.invoke() }
        val mapping by lazy { other?.let { runCatching { aligned(it) }.getOrNull() }.orEmpty() }
        val notes = mutableListOf<String>()
        for (roman in listOf(false, true)) {
            val tr = options.translation
            val ro = options.romanization
            val enabled = if (roman) ro.enabled else tr.enabled
            val format = if (roman) ro.format else tr.format
            val original = entries(roman)
            if (!enabled) {
                original.forEach { remove(it.node!!) }
                continue
            }
            val requested = if (roman) "" else tr.language
            val candidates = original.toMutableList()
            for (alt in metadata) {
                if (alt.roman != roman || alt.text.isBlank()) continue
                val p = keyed[alt.key]?.singleOrNull() ?: continue
                candidates += Entry(p, alt.lang, null, alt.text)
            }
            fun accepted(e: Entry) = e.text.isNotBlank() && (roman || tr.accepts(e.lang))
            var supplemented = false
            if (candidates.none(::accepted)) {
                other?.entries(roman)?.forEach { alt ->
                    if (accepted(alt)) mapping[alt.p]?.let {
                        candidates += Entry(it, alt.lang, null, alt.text)
                        supplemented = true
                    }
                }
            }
            val language = candidates.firstOrNull { accepted(it) && it.lang.equals(requested, true) && requested.isNotEmpty() }?.lang
                ?: candidates.firstOrNull(::accepted)?.lang
            val label = if (roman) "romanization" else "translation"
            if (language != null) {
                notes += listOf(label, language, if (supplemented) "from Zarz" else "")
                    .filter { it.isNotBlank() }.joinToString(" ")
            }
            val seen = mutableSetOf<Pair<Element, String>>()
            for (entry in candidates) {
                val node = entry.node
                val inline = node?.localName == "span"
                val nested = inline && node.parentNode != entry.p
                if (!accepted(entry) || (requested.isNotEmpty() && !entry.lang.equals(language, true))) {
                    if (node != null) remove(node)
                    continue
                }
                // A backing vocal has its own scope. Do not move its translation to the main singer.
                if (nested) continue
                if (!seen.add(entry.p to entry.lang.lowercase())) {
                    if (node != null && format != ExtraFormat.ORIGINAL) remove(node)
                    continue
                }
                if (node != null && (format == ExtraFormat.ORIGINAL || (inline && format == ExtraFormat.INLINE))) continue
                append(entry, roman, format != ExtraFormat.APPLE)
                if (node != null) remove(node)
            }
        }
        return render() to notes.joinToString(", ")
    }

    private fun render(): String {
        if (!changed) return source
        val writer = StringWriter()
        TransformerFactory.newInstance().newTransformer().apply {
            setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "yes")
        }.transform(DOMSource(doc), StreamResult(writer))
        return writer.toString()
    }
}
