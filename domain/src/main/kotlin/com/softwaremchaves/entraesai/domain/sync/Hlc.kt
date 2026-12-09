package com.softwaremchaves.entraesai.domain.sync

/*
 * Relógio lógico híbrido (HLC), decisão 8 em docs/dominio.md.
 * Ordena edições entre aparelhos: horário de parede (ms), contador para desempatar no mesmo ms e o id do
 * aparelho como último desempate. Mesmo com o relógio de um celular um pouco atrasado, uma edição feita
 * depois de ver outra sempre fica maior que ela (observe()).
 */
data class Hlc(val wallMillis: Long, val counter: Int, val deviceId: String) : Comparable<Hlc> {
    init {
        require(wallMillis in 0..MAX_WALL) { "wallMillis fora do intervalo: $wallMillis" }
        require(counter in 0..MAX_COUNTER) { "counter fora do intervalo: $counter" }
    }

    override fun compareTo(other: Hlc): Int = COMPARATOR.compare(this, other)

    /** Marca de prioridade mínima: itens do seed e fechamentos automáticos de mês. Nunca vence uma edição real. */
    val isBaseline: Boolean get() = wallMillis == 0L

    /**
     * Texto de largura fixa que ordena igual a [compareTo] (o servidor compara como texto).
     * Ex.: "001765300000000-000000-<deviceId>".
     */
    fun encode(): String = String.format(java.util.Locale.ROOT, "%015d-%06d-%s", wallMillis, counter, deviceId)

    companion object {
        const val MAX_WALL = 999_999_999_999_999L
        const val MAX_COUNTER = 999_999

        /** Baseline sem aparelho: igual em todos os aparelhos (seed). */
        val MIN = Hlc(0, 0, "")

        private val COMPARATOR = compareBy<Hlc>({ it.wallMillis }, { it.counter }, { it.deviceId })

        fun parse(text: String): Hlc {
            val parts = text.split('-', limit = 3)
            require(parts.size == 3 && parts[0].length == 15 && parts[1].length == 6) { "HLC inválido: $text" }
            return Hlc(parts[0].toLong(), parts[1].toInt(), parts[2])
        }
    }
}

/**
 * Relógio de um aparelho. [now] devolve o horário atual em ms; [initial] é o último HLC gravado
 * (o app persiste [last] para não andar para trás depois de reiniciar).
 */
class HlcClock(
    private val deviceId: String,
    private val now: () -> Long,
    initial: Hlc = Hlc.MIN,
) {
    var last: Hlc = initial
        private set

    /** Marca para uma edição local. Sempre maior que tudo o que este aparelho já gerou ou viu. */
    @Synchronized
    fun tick(): Hlc {
        val wall = maxOf(now(), last.wallMillis)
        val counter = if (wall == last.wallMillis) last.counter + 1 else 0
        return advance(wall, counter)
    }

    /** Registra um HLC recebido de outro aparelho, para que as próximas edições locais fiquem depois dele. */
    @Synchronized
    fun observe(remote: Hlc) {
        val wall = maxOf(now(), last.wallMillis, remote.wallMillis)
        val counter = when {
            wall == last.wallMillis && wall == remote.wallMillis -> maxOf(last.counter, remote.counter) + 1
            wall == last.wallMillis -> last.counter + 1
            wall == remote.wallMillis -> remote.counter + 1
            else -> 0
        }
        advance(wall, counter)
    }

    private fun advance(wall: Long, counter: Int): Hlc {
        // Estourar o contador exigiria ~1 milhão de edições no mesmo ms: passa para o ms seguinte.
        val next = if (counter > Hlc.MAX_COUNTER) Hlc(wall + 1, 0, deviceId) else Hlc(wall, counter, deviceId)
        last = next
        return next
    }
}
