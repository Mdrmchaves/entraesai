package com.softwaremchaves.entraesai.domain.sync

/*
 * Unidade de sincronização (decisão 8). Cada lançamento, entrada, item do plano, parcela, pagamento,
 * dispensa, marcação, status de mês, proposta e aviso de conflito vira um registro com chave estável.
 * O conteúdo ([payload]) é opaco aqui: o :app serializa e cifra; o domínio só decide qual versão vale.
 */

/** Tipo do registro. Vai em texto aberto para o servidor aplicar as permissões. */
enum class RecordKind {
    /** Plano e plano de meses fechados (menos parcelas). Só o dono grava; membro faz [PROPOSAL]. */
    PLAN,

    /** Parcelas: sincronizam direto, sem aprovação. */
    INSTALLMENT,

    /** Lançamentos, entradas, pagamentos, dispensas, marcações, status de mês e avisos de conflito. */
    DATA,

    /** Proposta de edição do plano feita por um membro. */
    PROPOSAL,
}

enum class DeviceRole { OWNER, MEMBER }

/** Quem pode gravar o quê. O servidor aplica a mesma regra. */
fun DeviceRole.canWrite(kind: RecordKind): Boolean = this == DeviceRole.OWNER || kind != RecordKind.PLAN

/**
 * Uma versão de um registro.
 * @param baseHlc versão de que esta edição partiu (nula quando o registro foi criado aqui). Serve para
 *   distinguir uma edição normal (partiu da versão anterior) de um conflito (ninguém viu a outra versão).
 * @param payload conteúdo serializado; nulo quando [deleted] (lápide).
 */
data class SyncRecord(
    val key: String,
    val kind: RecordKind,
    val hlc: Hlc,
    val baseHlc: Hlc?,
    val deleted: Boolean,
    val payload: String?,
) {
    init {
        require(key.isNotBlank()) { "chave vazia" }
        require(deleted == (payload == null)) { "lápide não tem conteúdo e registro vivo tem" }
    }

    /** Mesmo conteúdo visível (ignora as marcas de tempo). */
    fun sameContentAs(other: SyncRecord): Boolean = deleted == other.deleted && payload == other.payload

    companion object {
        /** Primeira versão de um registro criado neste aparelho. */
        fun created(key: String, kind: RecordKind, hlc: Hlc, payload: String) =
            SyncRecord(key, kind, hlc, baseHlc = null, deleted = false, payload = payload)

        /** Item do seed ou fechamento automático: perde para qualquer edição real e não gera aviso. */
        fun baseline(key: String, kind: RecordKind, payload: String) =
            SyncRecord(key, kind, Hlc.MIN, baseHlc = null, deleted = false, payload = payload)
    }
}

/** Nova versão editada a partir de [this]. */
fun SyncRecord.edited(hlc: Hlc, payload: String) = copy(hlc = hlc, baseHlc = this.hlc, deleted = false, payload = payload)

/** Lápide a partir de [this]: excluir também é uma edição. */
fun SyncRecord.deletedAt(hlc: Hlc) = copy(hlc = hlc, baseHlc = this.hlc, deleted = true, payload = null)
