package com.vidal.ttmldownloader.download.output

/**
 * Gravações confirmadas de um download iniciado pela prévia. O SAF pode manter o mesmo ID.
 * Uma substituição muda a letra aberta. Uma descensura só atualiza o arquivo que estava aberto.
 * A thread do download escreve durante a rodada e a prévia lê após Job.running voltar a false.
 */
internal class PreviewWrites {
    data class File(val id: String, val name: String)

    private var replacement: File? = null
    private val corrections = mutableMapOf<String, File>()

    fun replaced(id: String, name: String) { replacement = File(id, name) }
    fun corrected(previousId: String, id: String, name: String) { corrections[previousId] = File(id, name) }

    fun forPreview(openId: String): File? = replacement ?: corrections[openId]
}
