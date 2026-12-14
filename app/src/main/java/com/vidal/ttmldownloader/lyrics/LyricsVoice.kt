package com.vidal.ttmldownloader.lyrics

import com.vidal.ttmldownloader.lyrics.LyricsTimeline.Side
import com.vidal.ttmldownloader.lyrics.LyricsVoiceEdit.VoiceTag
import com.vidal.ttmldownloader.util.scan

/** Identidade do arquivo, posição no editor e alinhamento são informações independentes. */
object LyricsVoice {
    private val buttons = listOf(VoiceTag.V1, VoiceTag.V2, VoiceTag.V3, VoiceTag.V4, VoiceTag.V5)
    private val number = Regex("""v([1-9]\d*)""")
    private val xmlId = Regex("""\s+xml:id\s*=\s*(["'])(.*?)\1""")
    private val type = Regex("""\s+type\s*=\s*(["'])(.*?)\1""")
    private val namespace = Regex("""\s+xmlns:ttm\s*=""")
    private const val TTM = "http://www.w3.org/ns/ttml#metadata"

    private fun slot(id: String): Int? = number.matchEntire(id)?.groupValues?.get(1)?.toIntOrNull()
    private fun group(id: String, kind: String) = kind == "group" || (kind == "other" && id == "v2000")

    internal fun ids(agent: String) = agent.split(LyricsText.WS)
    internal fun prefix(tag: VoiceTag): String? = when (tag) {
        VoiceTag.GP -> "D"
        VoiceTag.BG, VoiceTag.NONE -> null
        VoiceTag.EXTRA -> error("Choose an editable voice.")
        else -> tag.name.lowercase()
    }

    internal fun side(tag: VoiceTag) = when (tag) {
        VoiceTag.GP -> Side.CENTER
        VoiceTag.V2, VoiceTag.V4 -> Side.RIGHT
        else -> Side.LEFT
    }

    class Identity internal constructor(
        val id: String, val kind: String, val position: Int?, val lrc: String?,
        val originalDeclaration: String? = null,
    ) {
        val isGroup get() = group(id, kind)
        val tag get() = when {
            isGroup -> VoiceTag.GP
            position == null -> VoiceTag.EXTRA
            else -> buttons.getOrNull(position - 1) ?: VoiceTag.EXTRA
        }
        val side get() = when {
            id == "F" && !isGroup -> Side.RIGHT
            tag == VoiceTag.EXTRA && position != null && position % 2 == 0 -> Side.RIGHT
            else -> side(tag)
        }
        val losesMetadata get() = (kind != "person" && kind != "group") ||
            (if (isGroup) id != "v1000" else id != lrc) ||
            originalDeclaration?.let { it.contains(":name") || it.contains(":actor") || it.contains("xml:lang") } == true

        fun replacementRisk(next: Identity?, fromTtml: Boolean, toTtml: Boolean): String? {
            if (next == null) return "a singer could not be matched safely"
            if (isGroup != next.isGroup) return "a group assignment would change"
            if (fromTtml && !toTtml && losesMetadata) return "LRC cannot retain the original agent metadata"
            val same = when {
                !toTtml -> lrc == next.lrc
                fromTtml -> id == next.id && kind == next.kind
                else -> isGroup || id == next.id
            }
            if (!same) return "a singer assignment would change"
            if (fromTtml && toTtml && losesMetadata && originalDeclaration != next.originalDeclaration)
                return "agent metadata would change"
            return null
        }
    }

    /** M/F são aliases só quando a mesma letra não usa também v1/v2. */
    internal fun lrcIdentities(tokens: Set<String>): Map<String, Identity> {
        return tokens.associateWith { token ->
            val id = when (token) {
                "M" -> if ("v1" in tokens) "M" else "v1"
                "F" -> if ("v2" in tokens) "F" else "v2"
                "D" -> freeGroup(tokens)
                else -> token
            }
            val kind = if (token == "D") "group" else "person"
            Identity(id, kind, if (kind == "person") slot(id) else null, token)
        }
    }

    private fun freeGroup(used: Set<String>): String {
        if ("v1000" !in used) return "v1000"
        return generateSequence(1) { it + 1 }.map { "group$it" }.first { it !in used }
    }

    internal fun attribute(id: String?) = if (id == null) "" else " ttm:agent=\"$id\""
    // Um documento externo pode associar outro prefixo ao namespace de metadados.
    private val binding = Regex("""\s+xmlns:([\w.-]+)\s*=\s*["']http://www\.w3\.org/ns/ttml#metadata["']""")
    private val standard = Markup("ttm")
    internal fun markup(text: String): Markup {
        if (!text.contains(TTM)) return standard
        val root = LyricsText.TAG.scan(text).firstOrNull { it.groupValues[2].substringAfter(':') == "tt" } ?: return standard
        val aliases = binding.scan(root.value).map { it.groupValues[1] }.filter { it != "ttm" }.toList()
        if (aliases.isEmpty()) return standard
        return Markup((aliases + "ttm").joinToString("|", "(?:", ")") { Regex.escape(it) })
    }

    internal class Markup(prefix: String) {
        private val ref = Regex("""\s+$prefix:agent\s*=\s*(["'])(.*?)\1""")
        private val role = Regex("""\s+$prefix:role\s*=\s*(["'])(.*?)\1""")
        val declaration = Regex("""<$prefix:agent\b[^>]*?(?:/>|>.*?</$prefix:agent\s*>)""", RegexOption.DOT_MATCHES_ALL)

        fun agent(attrs: String) = ref.find(attrs)?.groupValues?.get(2)?.trim()?.ifEmpty { null }
        fun role(attrs: String) = role.find(attrs)?.groupValues?.get(2)

        fun withoutBackground(attrs: String): String {
            val match = role.find(attrs) ?: return attrs
            return if (match.groupValues[2] == "x-bg") attrs.removeRange(match.range) else attrs
        }

        fun setAgent(open: String, id: String?): String {
            val m = ref.find(open) ?: return if (id == null) open else open.dropLast(1) + attribute(id) + ">"
            return if (id == null) open.removeRange(m.range) else open.replaceRange(m.groups[2]!!.range, id)
        }
    }

    internal fun declare(id: String, kind: String) = "<ttm:agent type=\"$kind\" xml:id=\"$id\"/>"

    /** Um catálogo por documento. Reserva todos os IDs explícitos antes de atribuir botões a nomes. */
    internal class Catalog(text: String) {
        val markup = markup(text)
        private val kinds = linkedMapOf<String, String>()
        private val definitions = mutableMapOf<String, String>()
        private val used = mutableSetOf<String>()
        private val occupiedIds = mutableSetOf<String>()
        private val voices = linkedMapOf<String, Identity>()
        private val pending = linkedMapOf<String, String>()
        private val references = linkedSetOf<String>()
        private var selectedGroup: String? = null
        private var duplicate = false
        val invalid get() = duplicate || references.any { it !in kinds }
        val hasNestedAgents: Boolean

        init {
            val masked = LyricsText.maskCommentsAndCdata(text)
            for (m in markup.declaration.scan(masked)) {
                val open = m.value.substringBefore('>')
                val id = xmlId.find(open)?.groupValues?.get(2) ?: continue
                definitions[id] = text.substring(m.range)
                kinds[id] = type.find(open)?.groupValues?.get(2) ?: "person"
            }
            var nested = false
            for (tag in LyricsText.TAG.scan(masked)) {
                val attrs = tag.groupValues[3]
                xmlId.find(attrs)?.groupValues?.get(2)?.let { if (!occupiedIds.add(it)) duplicate = true }
                val value = markup.agent(attrs) ?: continue
                references += ids(value)
                if (tag.groupValues[2].substringAfter(':') != "p") nested = true
            }
            hasNestedAgents = nested
            used += occupiedIds
            used += references
            val all = kinds.keys + references
            val taken = all.mapNotNull(::slot).toSet()
            var next = 1
            for (id in all) {
                val kind = kinds[id] ?: "person"
                val position = if (kind != "person" || id == "M" || id == "F") null else slot(id) ?: run {
                    while (next in taken) next++
                    next++
                }
                val token = when {
                    group(id, kind) -> "D"
                    id == "M" || id == "F" -> id
                    position != null -> "v$position"
                    else -> null
                }
                voices[id] = Identity(id, kind, position, token, definitions[id])
            }
        }

        fun resolve(id: String?): Identity? = id?.let { voices[it] ?: Identity(it, "multiple", null, null) }

        fun forEdit(tag: VoiceTag): String? {
            if (tag == VoiceTag.GP) {
                selectedGroup?.let { return it }
                val group = voices.values.firstOrNull { it.kind == "group" } ?: voices.values.firstOrNull { it.isGroup }
                return (group?.id ?: ensure(freeGroup(used), "group")).also { selectedGroup = it }
            }
            val token = prefix(tag) ?: return null
            val id = voices.values.firstOrNull { it.tag == tag }?.id ?: token
            return ensure(id, "person")
        }

        fun importVoice(voice: Identity): String? {
            if (voice.kind == "multiple") return null
            val existing = voices[voice.id]
            if (existing != null && existing.kind != voice.kind) {
                if (voice.isGroup) return forEdit(VoiceTag.GP)
                return null
            }
            // Declarações externas podem depender de namespaces ausentes no destino.
            val original = voice.originalDeclaration
            if (original != null && !original.startsWith("<ttm:agent") && voice.id !in kinds) return null
            return ensure(voice.id, voice.kind, original)
        }

        private fun ensure(id: String, kind: String, original: String? = null): String {
            if (id in kinds) {
                check(kinds[id] == kind) { "Conflicting TTML agent $id." }
                return id
            }
            if (id !in pending) {
                check(id !in occupiedIds) { "XML ID $id is already in use." }
                pending[id] = original ?: declare(id, kind)
                used += id
            }
            return id
        }

        /** Só insere declarações novas. Não reordena nem reescreve os agentes do arquivo. */
        fun finish(input: String): String {
            check(!duplicate) { "Duplicate XML IDs in the original lyrics." }
            val masked = LyricsText.maskCommentsAndCdata(input)
            val tags = LyricsText.TAG.scan(masked)
            if (references.any { it !in kinds && it !in pending }) {
                val remaining = tags.mapNotNull { markup.agent(it.groupValues[3]) }.flatMap { ids(it) }.toSet()
                for (id in remaining) if (id !in kinds && id !in pending) ensure(id, "person")
            }
            val root = tags.first { it.groupValues[2].substringAfter(':') == "tt" }
            var out = input
            if (pending.isNotEmpty()) {
                val add = pending.values.joinToString("")
                val head = tags.firstOrNull { it.groupValues[2] == "head" }
                val meta = tags.takeWhile { it.groupValues[2] != "body" }.firstOrNull { it.groupValues[2] == "metadata" }
                val parent = meta ?: head
                val content = if (meta == null) "<metadata>$add</metadata>" else add
                out = when {
                    parent == null -> input.replaceRange(root.range, root.value + "<head>$content</head>")
                    parent.groupValues[4].isNotEmpty() -> input.replaceRange(parent.range,
                        parent.value.dropLast(2) + ">" + content + "</" + parent.groupValues[2] + ">")
                    else -> {
                        val close = tags.first { it.groupValues[1] == "/" && it.groupValues[2] == parent.groupValues[2] }
                        val at = close.range.first
                        input.substring(0, at) + content + input.substring(at)
                    }
                }
            }
            if (!namespace.containsMatchIn(root.value) && out.contains("ttm:")) {
                out = out.replaceRange(root.range, root.value.dropLast(1) + " xmlns:ttm=\"$TTM\">")
            }
            check(!Catalog(out).invalid) { "Unresolved or duplicate TTML agents." }
            return out
        }
    }
}
