# Spec: cotação da PJ atualizada pelas transações (0.6.0)

## Regra (o que o usuário pediu)
1. A cotação do mês aberto começa em 6,0000 (`INITIAL_RATE = 60_000`), identificada como valor inicial.
2. Cada retirada ou pagamento com valor em real e na moeda da conta atualiza a cotação: `effectiveRate(brlAmount, amount)`.
   A cotação da nota (entrada) NÃO participa.
3. Vale a transação de data mais recente, não a última digitada. Na mesma data, a gravada por último (hlc da linha; depois a chave).
4. Apagar ou corrigir uma transação refaz a cotação. Por isso ela é CALCULADA na leitura, nunca gravada pela transação.
5. O valor digitado no Plano vale até a próxima transação. Campo vazio ou zero volta ao automático.
6. Só muda a previsão de item não pago. Item pago usa a cotação do próprio pagamento. Mês fechado guarda, no fechamento, a cotação vigente e não muda mais.
7. Aviso, sem bloquear, se a cotação digitada na retirada ou no pagamento diferir mais de 10% da vigente.

## Domínio (`Business.kt`, com testes em `BusinessTest.kt`)
- `BusinessPlan` ganha `val plannedRateSetAt: Long = 0`, logo depois de `plannedRate` (use argumentos nomeados onde o construtor for posicional): quando `plannedRate`
  foi digitada (ms); 0 = nunca, ou valor de antes desta versão. Só tem sentido no plano atual. `withCurrency` zera os dois juntos em todos os ramos que mudam a moeda.
- `const val INITIAL_RATE = 60_000L`
- `data class RateConversion(val date: LocalDate, val recorded: Hlc, val key: String, val rate: Long, val kind: RateSource)`; `recorded` é o hlc da linha.
- `enum class RateSource { INITIAL, TYPED, WITHDRAWAL, PAYMENT }`
- `data class CurrentRate(val rate: Long, val source: RateSource, val date: LocalDate? = null)` (`date` só para WITHDRAWAL e PAYMENT).
- `fun currentRate(typed: Long, typedAt: Long, typedDate: LocalDate?, conversions: List<RateConversion>): CurrentRate`
  - `latest` = maior por (date, recorded, key), só com rate > 0.
  - Sem digitada (`typed <= 0`): `latest`, ou INITIAL.
  - Digitada com `typedAt == 0`: `latest`, ou TYPED.
  - Digitada com `typedAt > 0`: só concorrem conversões com `date >= typedDate` E `recorded.wallMillis > typedAt`; a maior delas, ou TYPED.
- `fun isUnusualRate(new: Long, current: Long): Boolean`: os dois > 0 e |new − current| × 10 > current. Só inteiros.
- `BusinessBooks` ganha `val rate: CurrentRate? = null` (nulo em conta em real). O plano do mês aberto dentro de `books` já vem com `plannedRate` = cotação vigente, então `estimateRate` e a cascata não mudam.

## Repositório (`BusinessRepository.kt`)
- Conversões: retiradas vivas e pagamentos vivos com `brlAmount`, de TODOS os meses cuja moeda é a atual: o aberto e os fechados da sequência contígua mais recente com a mesma moeda
  (mesma ideia de `sameCurrencyMonths()`). Lançamento de mês de outra moeda não participa. O mês do pagamento é o campo `month`; a DATA usada na ordenação é a do pagamento.
- `typedDate` = data local de `plannedRateSetAt` (`ZoneId.systemDefault()`), nula se 0.
- `books`: monta o plano aberto com a cotação vigente e preenche `rate`. O cálculo entra uma única vez, reusado também pelas escritas (função privada que recebe os dados, não dois algoritmos).
- `currentPlan()` continua devolvendo o plano GRAVADO (cru). `updatePlan` aplica a mudança sobre o cru: a cotação vigente nunca é gravada no plano atual por editar outro campo.
- `close(...)` do mês aberto (virada em `start`, religar em `setEnabled` e o mês do aparelho que ficou para trás em `importBackup`): o snapshot leva a cotação vigente em `plannedRate` e `plannedRateSetAt = 0`.
  Fechamentos vindos do arquivo de backup usam o plano do arquivo; o `fileOpen` que fecha com o plano do arquivo usa a cotação gravada dele, ou, se for 0, a vigente.
- `changeCurrency`: converte pela cotação vigente. O erro "Informe a cotação prevista antes de trocar" deixa de ser possível: remova.
- Nova `suspend fun setPlannedRate(month, rate, nowMillis = System.currentTimeMillis()): Int`: mês aberto grava `plannedRate` e `plannedRateSetAt` (os dois 0 se rate <= 0); mês fechado grava só `plannedRate`.
  Igual à cotação vigente: não grava nada e devolve 0. Devolve o número de propostas, como `updatePlan`.
- `costNames`, `currency`, propostas de membro: sem mudança.

## Persistência e sync
- `BusinessPlanSettingsEntity`: coluna `plannedRateSetAt` INTEGER NOT NULL com `@ColumnInfo(defaultValue = "0")`. Banco v8 com `AutoMigration(7, 8)`. NÃO altere 1.json a 7.json. `migrateV6toV7` continua gerando exatamente o esquema 7: não a mude.
- `BusinessSettingsPayload`: `@EncodeDefault(EncodeDefault.Mode.NEVER) val plannedRateSetAt: Long = 0`, no fim. Com 0 o JSON tem de ficar idêntico ao da 0.5.0 (senão surgem conflitos falsos); teste isso.
- `BusinessPlanDto` (backup): `val plannedRateSetAt: Long = 0`, no fim. `BACKUP_SCHEMA_VERSION` = 6; v1 a v5 continuam aceitos. Confira onde a versão máxima é validada e os testes de formato.
- `Descriptions.kt`: `plannedRateSetAt` não é descrito. Zero na proposta de cotação aparece como "automática", e não "não informada" (só no texto da cotação prevista).
- Aparelhos na 0.5.0 ignoram o campo novo.

## Telas (textos em pt-BR, com acentos; nenhuma regra em Composable)
- Plano da PJ, campo "Cotação prevista": mostra a vigente. Embaixo, no mês aberto:
  - INITIAL: `Valor inicial. Atualiza sozinha na próxima retirada ou pagamento em real.`
  - TYPED: `Digitada por você. Vale até a próxima retirada ou pagamento em real.`
  - WITHDRAWAL: `Da retirada de 05/12.`; PAYMENT: `Do pagamento de 05/12.`
  - Troque o texto "Ela só muda quando você mudar aqui." por: `Estima o que ainda não foi pago. O que já foi pago não muda.` Mês fechado: `Cotação guardada no fechamento do mês.`
- Mês da PJ: "na cotação prevista, X" vira "na cotação X". Com fonte INITIAL, mês aberto e conta em moeda estrangeira, WarnNote `Usando a cotação inicial de 6,0000. Ajuste no Plano, se precisar.` com o link "Abrir o Plano".
  O aviso de `rateMissing` fica, para meses fechados antigos sem cotação.
- Projeção da PJ: a nota passa a ` Custos em real usam a cotação de 6,1200.`; com INITIAL, ` Custos em real usam a cotação inicial de 6,0000: ajuste no Plano.`
- Nova retirada e painel de pagamento em real: com `isUnusualRate`, WarnNote `Cotação de 61,2000, bem diferente da atual (6,0000). Confere?`. O salvar continua permitido. A decisão vem do ViewModel ou de função do domínio.

## Docs e versão
- `docs/dominio.md`: seção PJ (cotação, "Limite conhecido", o que a tela mostra), decisões 4, 8 e 10 (nova revisão em 27/12/2026, com o motivo: o usuário quer a cotação acompanhando as transações, visível no campo), glossário.
  README (backup v6, versão). `app/build.gradle.kts`: versionCode 6, versionName "0.6.0".

## Testes
- Domínio: cada ramo de `currentRate` (inicial; digitada sem data; digitada vencendo transação do mesmo dia gravada antes; transação do mesmo dia gravada depois; transação atrasada; empate por hlc e por chave), limites de `isUnusualRate` (10% exato não avisa).
- JVM: payload igual ao antigo com 0, e ida e volta com valor; backup v5 lido e v6 ida e volta; esquema: v8 só acrescenta a coluna em `business_plan_settings` (`SchemaAfterV4Test`).
- Aparelho (só escrever e compilar, NUNCA rodar): retirada muda a vigente e a previsão do não pago, mas não o pago; apagar volta; digitar vale até a próxima; editar outro campo do plano não grava a vigente;
  virada guarda a cotação no mês fechado e uma retirada nova não muda esse mês; moeda trocada ignora as conversões antigas; MigrationTest 7 → 8.
- Corrija testes existentes cujo resultado muda pela regra (ex.: plano sem cotação agora mostra 60_000 em `books`). Não afrouxe nem apague teste por outro motivo.

## Limites para quem implementa
- Dinheiro e cotação em Long; nada de Float/Double. Identificadores em inglês, comentários e docs em pt-BR, no estilo do código em volta.
- Não faça commit, push, adb, installDebug, installRelease nem connectedAndroidTest. Não mexa em `server/` nem em outro worktree.
- Ao mudar o esquema: rode `./gradlew :app:kspReleaseKotlin` SOZINHO antes (debug e release em paralelo corrompem o JSON do esquema). Depois
  `./gradlew --parallel --continue :domain:test :app:testDebugUnitTest :app:compileDebugAndroidTestKotlin -q`. Não há Python na máquina; use node ou sed.
- Ao terminar, relate: arquivos mudados, resultado dos testes, desvios da spec e dúvidas.
