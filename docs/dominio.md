# Domínio: Entra&Sai (orçamento mensal)

Dinheiro em centavos (Long). Moeda única do PF: BRL. A PJ tem uma moeda principal própria (seção PJ). O protótipo em docs/prototipo/index.html implementa tudo abaixo; em caso de dúvida, ele é a referência de comportamento.

## Glossário PT ↔ EN (use o inglês no código)
| PT | EN |
|---|---|
| Receita (prevista) / Entrada | Income (planned) / IncomeEntry |
| Oferta | Offering (2% da receita) |
| Reserva | Savings |
| Desfrute | Leisure (envelope mensal) |
| Capital de giro | CashReserve (dinheiro/Pix para imprevistos) |
| Gastos fixos no extrato | BankFixedCost |
| Gastos fixos no cartão | CardFixedCost |
| Parcela | Installment |
| Variáveis (categorias) | VariableCategory |
| Lançamento | Expense |
| Pagamento de conta | BillPayment |
| Teto do cartão | CardCeiling |
| Disponível no cartão | CardAvailable |
| Valor disponível para gasto | SpendableAmount |
| Margem livre | FreeMargin |

Glossário da PJ (nomes reais do código, em Business.kt):
| PT | EN |
|---|---|
| PJ (conta da empresa) | Business (BusinessBooks, BusinessPlan) |
| Moeda da conta | BusinessCurrency (EUR, USD, BRL) |
| Caixa inicial | openingCash |
| Receita prevista (da PJ) | plannedIncome |
| Cotação prevista | plannedRate |
| Quando a cotação foi digitada | plannedRateSetAt |
| Cotação inicial (6,0000) | INITIAL_RATE |
| Cotação vigente (e de onde veio) | CurrentRate, currentRate, RateSource |
| Cotação informada por retirada ou pagamento | RateConversion |
| Cotação fora do comum (aviso) | isUnusualRate |
| Receita completa | incomeComplete |
| Entrada (nota) | BusinessIncomeEntry |
| Cotação da nota | noteRate |
| Cotação das estimativas (a prevista; no mês aberto, a vigente) | estimateRate |
| Alíquota do imposto sobre as notas | taxBasisPointsOfNotes |
| Imposto | TAX_ID |
| Pró-labore bruto | grossProLabore |
| INSS | INSS_ID |
| Dízimo | TITHE_ID, titheEnabled |
| Custo (operacional ou eletivo) | BusinessCost |
| Custos operacionais | operationalCosts |
| Custos eletivos | electiveCosts |
| Pagamento (de um item da PJ) | BusinessPayment |
| Custo dispensado no mês (da PJ) | BusinessSkip |
| Retirada (distribuição de lucros) | BusinessWithdrawal |
| Disponível para distribuir | available |
| Sobra do mês (vai para o caixa) | remaining |
| Caixa que veio do mês anterior | carriedCash |
| Linha do tempo da PJ | BusinessTimelineRow |
| Virada do mês | start / rollover |
| Snapshot do plano de mês fechado | BusinessPlanDto (planJson) |

## Dados
- Plano (vale para todos os meses): receita prevista; ofertaPct (padrão 2); reserva; desfrute (limite mensal); capital de giro; fixos no extrato (nome, valor, dia 1..31 opcional); fixos no cartão (nome, valor); parcelas; categorias de variáveis (nome, previsto mensal).
- Mês: entradas (nome, valor, data); lançamentos (nome, valor, data, categoria, forma = CARTAO ou DINHEIRO); pagamentos de contas fixas (valor real e data, por conta); marcações de pago para Oferta e Reserva.
- Categorias de variáveis (fixas; só o previsto de cada uma é editável): Alimentação básica, Alimentação supérflua, Combustível, Genérico, Reembolsáveis (decisão 9). Existe ainda a categoria especial Desfrute (não é variável).
- Parcela no protótipo: nome, valor da parcela, `start` (0 = cobra no mês aberto, 1 = só no mês seguinte) e `left` (parcelas restantes, 99 = sem fim no horizonte). Ver "Em aberto" item 2.

## Regras de cálculo (mês i; i = 0 é o mês aberto)
1. receita(0) = soma das entradas do mês, se o mês foi marcado como "receita completa" e houver alguma entrada; senão a receita prevista (ver Decisões, item 0; o protótipo não tem a marcação). receita(i>0) = prevista.
2. oferta = round(receita × ofertaPct / 100); alocações = oferta + reserva + desfrute; saldoParaGastos = receita − alocações.
3. fixosExtrato(0) = soma dos fixos, usando o valor REAL pago quando a conta já foi paga e 0 quando foi dispensada no mês (decisão 7); fixosExtrato(i>0) = valores previstos.
4. teto = saldoParaGastos − fixosExtrato − capitalDeGiro.
5. disponívelNoCartão = teto − soma(fixos no cartão).
6. parcelas(i) = soma dos valores das parcelas ativas no mês i. Ativa se i ≥ start e i < start + left.
7. valorDisponível = disponívelNoCartão − parcelas(i).
8. variáveis(0) = soma dos lançamentos com forma CARTAO e categoria ≠ Desfrute. variáveis(i>0) = soma dos previstos das categorias.
9. margemLivre = valorDisponível − variáveis.
10. usoDoCartão = fixosCartão + parcelas(0) + variáveis(0); pct = uso / teto. Status: < 80% ok; ≥ 80% atenção; ≥ 100% estourou.
11. Capital de giro usado = soma dos lançamentos DINHEIRO (categoria ≠ Desfrute). Só informativo (barra de progresso).
12. Desfrute gasto = soma dos lançamentos da categoria Desfrute, em qualquer forma. Barra de progresso contra o limite mensal. Não entra em nenhuma conta acima.
13. Projeção: 12 meses a partir do mês aberto. Mês 0 usa o realizado; os demais usam o previsto. Variáveis previstos começam em 0, como na planilha original. Desde a decisão 10, a tela mostra também os meses fechados antes do aberto (com o que aconteceu, pelo snapshot de cada um), com rolagem: 6 meses visíveis, setas ‹ e › andando 6 meses, e botão "Voltar para o mês atual" quando ele sai da tela. A PJ usa a mesma tela, com a linha do tempo da PJ (seção PJ).

## Contas do mês (checklist)
- Itens: Oferta (dia 5), Reserva (dia 5) e os fixos no extrato. Desfrute NÃO é conta.
- Cada "dia" vira uma data dentro do período do mês (decisão 6): com período 02/10 a 01/11, dia 5 = 05/10 e dia 1 = 01/11. Ordenar por essa data; itens sem dia vão para o fim.
- Fixo: ao marcar como pago, pedir valor real (preenchido com o previsto) e data. O valor real passa a valer no mês (regra 3). Desfazer exige confirmação.
- Fixo dispensado (decisão 7): fora do "Falta pagar", das atrasadas, da "próxima" e do "N de M pagas" (o resumo mostra quantas foram dispensadas). Aparece riscado; desfazer exige confirmação.
- Oferta e Reserva: só marcação, sem valor.
- Atrasada: tem data, não foi paga e data < hoje, e só se hoje estiver dentro do período do mês. "Próxima": primeira não paga com data ≥ hoje (ou a primeira não paga).
- Resumo (visível mesmo recolhido): barra de progresso por valor, "N de M pagas", próxima conta, selo de atrasadas, "Falta pagar R$ X". O estado aberto/fechado é lembrado.

## Lançar
- Gasto: valor, nome, categoria, forma (Cartão ou Dinheiro/Pix), data (dentro do mês). Nome repetido sugere a categoria da última vez. Nome vazio usa o nome da categoria.
- Parcelado: nome, valor da parcela, total (1..98) e "parcela deste mês" (0..total). Se ≥ 1: começa agora com restantes = total − atual + 1. Se 0: começa no mês seguinte com restantes = total.
- Entradas só se criam no bloco "Entradas do mês" da tela Mês.

## Tela Mês, ordem dos blocos
Margem livre · Limite do cartão (barra empilhada fixos/parcelas/variáveis, marca em 80%) · Capital de giro · Desfrute · Entradas do mês · Contas do mês (acordeão) · Parcelas · Variáveis no mês (por categoria, com quantidade de lançamentos) · Como o número é calculado.
Outras telas: Lançar, Projeção (gráfico de barras da margem com rolagem + tabela mensal), Plano (editar tudo + backup JSON).

## Entrada de dinheiro (campo de texto)
Aceita "1.234,56", "12,5", "12.50" e "1.500" (= 1500). Fora desses formatos, 0.

## Casos de referência (centavos). Todos passam em docs/prototipo/check.js
Base (out/2026, protótipo, dados fictícios): receita 900.000; reserva 100.000; desfrute 40.000; giro 40.000; oferta 2%.
Fixos extrato: 220.000 + 12.000 + 18.000 + 8.000 + 65.000 + 120.000 + 3.500 + 12.000 + 6.000 = 464.500.
Fixos cartão: 25.000 + 1.000 + 9.000 + 2.190 + 22.000 = 59.190.
Parcelas: 45.000 (restam 2) + 18.000 (restam 8) + 15.000 (sem fim).
Lançamentos de outubro (cartão): 25.000 + 12.000 + 4.500 = 41.500.
- saldoParaGastos 742.000; teto 237.500; disponívelNoCartão 178.310; parcelas(0) 78.000; valorDisponível(0) 100.310; margemLivre(0) 58.810; uso do cartão 178.690 (75,24%, status ok).
- valorDisponível por mês (out..set): 100.310 · 100.310 · 145.310 ×6 · 163.310 ×4.
- Água paga por 13.500 (previsto 12.000): fixosExtrato 466.000; teto 236.000; margemLivre 57.310. Mês seguinte continua com o previsto (464.500).
- Entrada extra de 50.000 no mês: receita 950.000; oferta 19.000; teto 286.500; margemLivre 107.810. Mês seguinte continua com a receita prevista.
- Lançamento de Desfrute de 12.000: desfruteGasto 12.000; variáveis e margemLivre inalterados.
- Parcela nova com start = 1 e left = 3 e valor 50.000: soma 0 no mês 0, 50.000 nos meses 1 a 3, 0 no mês 4.

## PJ (conta da empresa, opcional)
Fluxo separado do PF: nenhum número de um entra no cálculo do outro. Nasce desligada e só aparece depois de ligada no Plano. Desligar esconde a PJ e não apaga nada.

Dados:
- Conta: uma moeda principal (Euro, Dólar ou Real) e o caixa inicial (o que já estava na conta quando você começou a usar a PJ).
- Plano (vale para o mês aberto e os futuros; cada mês fechado guarda o seu): receita prevista e cotação prevista (esta ignorada em conta em real); alíquota do imposto sobre o total das notas em real; pró-labore bruto em real; alíquota do INSS sobre o pró-labore (padrão 11%); dízimo ligado ou não; custos operacionais e eletivos (nome, valor, dia opcional 1 a 31, e se o valor está em real ou na moeda da conta).
- Mês: entradas (nome, valor na moeda da conta, cotação da nota em real, data); marcação "receita completa"; retiradas (nome, valor que saiu da conta, valor em real, data); pagamentos por (mês, custo): valor que saiu da conta e, se a conta não é em real, o valor em real.
- O mês da PJ é o mês do calendário. Entrada e retirada têm data dentro do mês. Pagamento vale entre o dia 1 do mês e o último dia do 2º mês seguinte (o DAS vence no mês seguinte).
- Custo dispensado (27/12/2026, mesma ideia da decisão 7): qualquer item dos operacionais (inclusive imposto e INSS) ou dos eletivos pode ser dispensado num mês, aberto ou fechado, sem sair do plano. Vale 0 naquele mês; os meses futuros seguem o previsto. Dispensar um operacional aumenta a base do dízimo. Guardado por (mês, custo): dispensar apaga o pagamento, pagar apaga a dispensa e, se as duas existirem, vale o pago. O dízimo não se dispensa (desliga-se no plano). Dispensa não conta como lançamento (troca de moeda, religar a PJ). Sincroniza como `data` (`business/skip/{mês}/{custo}`). Banco v6, backup v5 (`business.skips`).
- Remover um custo apaga o pagamento e a dispensa dele só no mês editado (aberto ou fechado). Imposto, INSS e dízimo nunca são apagados assim.

Cascata do mês (tudo na moeda da conta; imposto e INSS nascem em real):
1. Receita: no mês aberto, a prevista até marcar "receita completa" com pelo menos uma entrada; depois, a soma das entradas. Mês fechado: sempre a soma das entradas. Mês futuro: a prevista.
2. Notas em real: soma de cada entrada convertida pela cotação da própria nota.
3. Imposto: alíquota × notas em real, arredondado meio para cima.
4. INSS: alíquota × pró-labore bruto.
5. Operacionais: imposto, INSS e custos operacionais. Cada item vale o pagamento do mês se foi pago, 0 se foi dispensado; senão, o previsto. Imposto e INSS, em real, viram moeda da conta pela cotação prevista (no mês aberto, a vigente).
6. Sobra após operacionais = receita − operacionais.
7. Dízimo = 10% da sobra após operacionais (zero se ela for negativa), se ligado.
8. Sobra após dízimo = sobra após operacionais − dízimo.
9. Eletivos: pago, 0 se dispensado, ou previsto.
10. Disponível = sobra após dízimo − eletivos.
11. Sobra do mês = disponível − retiradas do mês. Vai para o caixa; negativa sai do caixa.

Cotação das estimativas (converte o que está em real e ainda não foi pago):
- Conta em real: não há conversão.
- Senão, é a cotação prevista. No mês aberto ela é a **cotação vigente**, calculada na leitura (nunca gravada pela transação):
  - Começa em 6,0000, identificada como valor inicial.
  - Cada retirada ou pagamento com valor em real e na moeda da conta informa uma cotação (real ÷ moeda). A cotação da nota não participa.
  - Vale a transação de data mais recente (no pagamento, a data do pagamento), não a última digitada. Na mesma data, a gravada por último (hlc da linha; depois a chave). Apagar ou corrigir uma transação refaz a cotação.
  - Participam o mês aberto e os fechados seguidos mais recentes com a moeda atual.
  - A digitada no Plano vale até a próxima transação (de data igual ou posterior à digitação e gravada depois). Campo vazio ou zero volta ao automático. Digitar o mesmo valor da vigente não grava nada. Valor digitado antes da 0.6.0 (sem a data) perde para qualquer transação.
- Só muda a previsão do que não foi pago: item pago usa o que saiu no próprio pagamento.
- O mês fechado guarda, no fechamento, a cotação vigente, e uma transação nova não o muda. O plano de um mês fechado pode ser corrigido no Plano.
- A cotação da nota vale só para a base do imposto daquela nota.
- Cotação digitada na retirada ou no pagamento que difira mais de 10% da vigente: aviso, sem bloquear.
- Limite conhecido: a vigente é a da última operação, que pode ser antiga ou fora do comum (taxa de um banco, erro de digitação). Uma diferença de 3% na cotação muda 3% no que falta pagar, até a próxima operação, um valor digitado no Plano ou o pagamento da conta. Em aparelhos diferentes, a ordem na mesma data depende do relógio de cada um.
- Mês fechado antigo sem cotação (antes da 0.6.0), com valor em real a converter (sem pagamento nem dispensa): a tela avisa que falta a cotação e os totais ficam incompletos.

Como a tela mostra (conta em moeda estrangeira):
- Plano: o campo "Cotação prevista" mostra a vigente e, no mês aberto, de onde ela veio (valor inicial, digitada, da retirada ou do pagamento de tal dia). No mês fechado, a guardada no fechamento.
- Mês: "na cotação X"; com a cotação inicial no mês aberto, um aviso com o link para o Plano. A Projeção diz qual cotação os custos em real usam.
- Conta em real sem pagar: o valor em real é o principal, com "cerca de" na moeda da conta embaixo. Paga: o principal é o que saiu da conta, com o real e a cotação que saiu. Dispensada: o previsto riscado.
- Totais ficam na moeda da conta. O dos operacionais leva "estimado" enquanto há conta em real sem pagar ou o imposto usa a receita prevista; o dos eletivos, enquanto há conta em real sem pagar; o do dízimo, enquanto ele não foi pago e a receita não está completa ou falta pagar algum operacional.

Caixa:
- Caixa que veio = caixa inicial + sobras de todos os meses anteriores da mesma moeda. Meses de outra moeda não entram.
- Caixa previsto no fim do mês = caixa que veio + sobra do mês.

Linha do tempo (Projeção da PJ):
- Os meses fechados da moeda atual, o mês aberto e os 11 seguintes, com o caixa acumulado a partir do caixa inicial.
- Meses futuros usam o plano aberto, com a cotação vigente, e supõem que você não distribui mais nada.
- Meses fechados usam o próprio snapshot.

Virada:
- Com a PJ ligada, ao virar o mês, o mês aberto fecha com um snapshot do plano atual e o novo mês abre (mesma regra do PF, item 1). Meses fechados seguem editáveis: entradas, retiradas, pagamentos, "receita completa" e o plano do mês, que altera só o snapshot dele.

Ligar e desligar:
- Primeira vez: cria a PJ zerada (plano padrão, caixa inicial 0) com o mês de hoje como aberto.
- Desligar: só muda a flag. Nada é apagado.
- Ligar de novo meses depois: se o mês aberto guardado tem entrada, retirada ou pagamento, ele fecha com snapshot; se não tem, não fecha. Os meses intermediários não geram snapshot, e o mês de hoje abre. Motivo: com a PJ desligada, nenhum custo entra no caixa.

Troca de moeda:
- Só no mês aberto e só se ele não tem entradas, retiradas nem pagamentos. Senão, o app recusa e pede um mês sem lançamentos.
- Para real: custos e receita prevista são convertidos pela cotação vigente.
- De real para outra moeda: os custos continuam em real, e a receita prevista e a cotação zeram. Informe de novo.
- Entre moedas estrangeiras: os números ficam e você revisa. A cotação prevista zera e volta ao automático.
- Em todos os casos, o caixa inicial zera.

Caso de referência da PJ (dados fictícios, conta em euro, mês com receita completa, dízimo ligado):
entrada de € 5.000,00 com nota a 6,0000; imposto 6%; pró-labore R$ 2.000,00; INSS 11%; operacionais R$ 600,00 e € 50,00; eletivos € 200,00.
- Notas R$ 30.000,00; imposto R$ 1.800,00 = € 300,00; INSS R$ 220,00 = € 36,67; operacionais € 486,67; resta € 4.513,33.
- Dízimo € 451,33; resta € 4.062,00; disponível € 3.862,00.

## Decisões (antes "Em aberto"; decididas em 31/10/2026)
0. Receita do mês aberto (muda a regra 1): usa a receita PREVISTA até o usuário marcar "receita do mês completa"; marcada, usa a soma das entradas do mês (se houver alguma). Meses futuros: prevista. **REVISAR no futuro**: alternativa considerada era max(soma das entradas, prevista). Consequência nos casos de referência: o caso "entrada extra de 50.000" pressupõe a marcação; sem marcação, a receita continua 900.000.
1. Virada de mês: o mês aberto é o mês cujo período contém hoje. Ao virar, o mês anterior é fechado com um snapshot do plano efetivo daquele mês. Revisto em 31/10/2026: meses fechados são EDITÁVEIS (lançamentos, entradas, contas, "receita completa" e o próprio plano do mês, que altera só o snapshot dele). Como não há saldo carregado entre meses, editar o passado não muda o mês aberto nem a projeção (exceção: compra parcelada, ver item 2). O dia de fechamento de um mês fechado não muda.
2. Parcelas com data absoluta: primeiro mês (YearMonth), valor e total (nulo = sem fim). Ativa no mês m se 0 ≤ meses(primeiroMês→m) < total. Lançar parcelado no mês M (aberto ou fechado) com "parcela deste mês" = a ≥ 1: primeiroMês = M − (a − 1); a = 0: primeiroMês = M + 1. O seed (restam N) vira primeiroMês = out/2026, total = N. Decidido em 02/11/2026: compra parcelada lançada num mês FECHADO propaga. Ela entra no snapshot de M (sempre), nos meses fechados seguintes em que cobra e no plano atual se ainda não terminou; com isso o mês aberto e a projeção mudam, e a tela avisa antes e lista os meses alterados depois. Remover uma parcela no mês M tira a parcela de M em diante (fechados seguintes e plano atual); meses anteriores a M ficam como estão.
3. Pagamentos de fixos e marcações de Oferta/Reserva são por (mês, conta).
4. Backup v1: exportar/importar JSON com schemaVersion e UUIDs pelo seletor de arquivos do Android; importar faz upsert por id (não duplica). JSON com kotlinx.serialization. Importar substitui o plano e mescla o resto (lançamentos, entradas, pagamentos, marcações, meses fechados) por id/chave; o que só existe no aparelho fica. Os itens do seed têm UUIDs determinísticos, então restaurar num aparelho novo não duplica. O snapshot de mês fechado guarda só o plano (formato do backup); os números são recalculados do snapshot + dados do mês, que ficam somente leitura. Desde a decisão 10, o backup está na v4 e leva também a PJ (campo `business`, opcional). Arquivo sem `business` não mexe na PJ do aparelho. Com `business`, substitui plano, ligada/desligada e caixa inicial, mescla o resto por id ou chave e importa meses fechados só se forem anteriores ao mês aberto. Se o aparelho não tem PJ, o mês aberto vem do arquivo; se tem, fica o mais recente dos dois, e o mês aberto que ficou para trás fecha se tiver lançamentos. A v5 acrescenta os custos dispensados da PJ. A v6 acrescenta a data em que a cotação prevista da PJ foi digitada (`plannedRateSetAt`; banco v8). v1 a v5 continuam aceitos.
5. Percentual da oferta guardado em pontos-base (200 = 2%) sobre a receita, para não usar ponto flutuante. Arredondamento meio-para-cima, como Math.round.
6. Dia de fechamento (decidido em 31/10/2026; exemplo usado abaixo: fechamento no dia 2). O plano tem `closingDay` (1 a 28; vazio = fim do mês, mês do calendário). O MÊS INTEIRO segue esse período (cartão, dinheiro, entradas e contas): o dia de fechamento já pertence ao mês seguinte (a partir das 00:00). Com dia 2, "Outubro" vai de 02/10 a 01/11 (o nome é o do mês em que o período começa) e a virada acontece às 00:00 do dia 2. Dia 1 equivale ao mês do calendário. Cada mês usa o próprio dia: o período de m começa no dia seguinte ao fim de m−1 e termina na véspera do dia D de m+1. Mudar o dia vale só daqui para frente (o mês de transição fica mais longo ou mais curto, sem buraco). O primeiro mês do app começa no dia 1. Lançamentos com data fora do período do mês são recusados.
7. Conta dispensada (decidido em 03/11/2026): um fixo no extrato pode ser dispensado num mês (alguém pagou, crédito com a empresa etc.) sem sair do plano. Guardado por (mês, conta), como os pagamentos; dispensar apaga o pagamento do mês e pagar apaga a dispensa (se as duas existirem, vale o pago). No mês com realizado, o fixo dispensado vale 0 na regra 3, então o teto e a margem livre sobem pelo valor dele; meses futuros e a projeção seguem o previsto. Vale também para mês fechado. Só para fixos no extrato: Oferta e Reserva são alocações (regra 2), não contas. Sem motivo no MVP. Backup v3 leva as dispensas (billSkips); v1 e v2 continuam aceitos.
8. Sincronização entre aparelhos (decidido em 09/12/2026). Objetivo: o casal usa o mesmo orçamento em dois celulares. O app continua offline-first: tudo é gravado no Room e sincroniza quando há rede.
   - Servidor: Cloudflare Workers + D1, plano gratuito (pasta `server/`, TypeScript). Ele só guarda registros cifrados e não conhece nenhuma regra do domínio.
   - Criptografia de ponta a ponta obrigatória. A chave do orçamento é gerada no aparelho e nunca vai ao servidor. Ficam em texto aberto apenas a chave do registro, a marca de tempo (HLC) e o tipo do registro (`plan`, `installment`, `data` ou `proposal`).
   - Orçamento compartilhado: sem conta de usuário. Quem cria o orçamento é o DONO (um aparelho). Os outros aparelhos são MEMBROS e entram por QR com convite de uso único que expira em 10 minutos. O QR leva o endereço do servidor, o id do orçamento, o convite e a chave.
   - Só o dono convida e remove aparelhos. Um membro pode sair do orçamento. O servidor recusa convites e remoções feitos com token de membro.
   - Ao criar o orçamento, o app mostra uma vez o código de recuperação (guardado no servidor só como hash). Com ele, um aparelho novo vira dono, o antigo é revogado e a chave é recuperada. O dono também pode transferir a posse para outro aparelho do orçamento.
   - Plano (revisto em 09/12/2026): o membro pode editar o plano, mas a edição vira uma PROPOSTA que só vale depois que o dono aprovar. Até lá, todos os aparelhos (inclusive o do membro) calculam com o plano oficial, e o membro vê o item como "aguardando aprovação". Se o membro editar de novo o mesmo item, a proposta pendente dele é substituída. Ao aprovar, o dono grava o item como uma edição sua; ao recusar, a proposta fica marcada como recusada. Se o item mudou depois da proposta, o dono é avisado antes de aprovar. Vale também para o plano de meses fechados.
   - Exceção: parcelas (lançar parcelado, remover parcela e a propagação para meses fechados da decisão 2) sincronizam direto, sem aprovação.
   - O servidor recusa gravações de membro em registros `plan`. Membros gravam `installment`, `data` (lançamentos, entradas, pagamentos, dispensas, marcações, status de mês, avisos de conflito) e `proposal`.
   - Mesclagem: cada registro (cada lançamento, entrada, item do plano, pagamento, dispensa, marcação, status de mês e mês fechado) tem `updatedAt` (HLC: horário + contador + deviceId) e `deleted`. Excluir grava uma lápide em vez de apagar. Vence a versão com o HLC mais recente, e excluir conta como edição (a ação mais recente vence, sem preferência entre excluir e editar). A mesclagem não depende da ordem em que os dados chegam e repetir uma sincronização não muda nada.
   - Itens do seed e o fechamento automático de mês gravam com HLC mínimo, para nunca vencerem uma edição real (por exemplo, o seed de um aparelho novo não ressuscita itens que o dono apagou).
   - Regras que continuam valendo depois de mesclar: se existirem pagamento e dispensa do mesmo (mês, conta), vale o pago (decisão 7).
   - Conflito: duas versões do mesmo registro feitas sem que uma tenha visto a outra (cada versão leva o HLC da versão de que partiu). O app resolve sozinho pela regra acima e avisa nos dois aparelhos ("N conflitos resolvidos"), mostrando o que venceu e o que perdeu. Quem detecta o conflito grava um aviso de conflito (registro `data` com chave determinística, então detectar duas vezes não duplica), e o aviso sincroniza para os outros aparelhos. Cada conflito pode ser desfeito individualmente enquanto o registro não tiver sido editado de novo; desfazer grava a versão perdedora como uma nova edição e marca o aviso como resolvido. Um membro não desfaz conflitos do plano. Itens do seed e fechamentos automáticos que perdem não geram aviso, e duas exclusões do mesmo registro também não.
   - PJ (27/12/2026): sincroniza pelas mesmas regras. Plano (configurações, custos e meses fechados) é `plan`, então a edição de um membro vira proposta; entradas, retiradas, pagamentos, dispensas e status de mês são `data`. As chaves começam com `business/`. Ligar a PJ e o mês aberto dela são de cada aparelho (business_state) e não sincronizam: um celular pode mostrar a PJ e o outro não. Trocar a moeda da conta é só do dono, porque mexe em vários itens de uma vez. Ligar a PJ sem configurar nada não envia nada. Quando o dono aprova a remoção de um custo, o pagamento e a dispensa dele naquele mês saem junto.
   - Versões diferentes do app: a versão sem PJ ignora os registros `business/`. A PJ existiu só local nos bancos v5 e v6; a migração para o v7 dá a cada linha os metadados de sync e põe tudo na fila de envio. O aparelho também baixa tudo de novo (lastSeq volta a 0), para não perder o que ignorou. Num aparelho membro, o plano da PJ que já existia fica com prioridade mínima e não sobe: vale o do dono assim que chegar. Se a PJ está no celular do membro, leve-a para o do dono por backup. Enquanto o dono não atualizar, ele não deve aprovar propostas da PJ: a versão antiga não sabe aplicá-las.
   - Cotação automática (27/12/2026): a cotação vigente não sincroniza, é calculada em cada aparelho a partir das retiradas e pagamentos. O plano leva só a digitada e quando foi digitada; aparelhos na 0.5.0 ignoram o campo novo.
   - Mês aberto (app_state) é local de cada aparelho e não sincroniza.
   - Duplicatas reais (os dois lançam a mesma compra) não são conflito, porque os ids são diferentes. Fora do escopo desta decisão.
   - Meses fechados no sync: o plano de cada mês fechado é gravado item a item, como o plano atual (escopo = o mês; o plano atual tem escopo `current`). Na virada, cada aparelho copia o plano atual para o mês que fechou com HLC mínimo (baseline). O snapshot que o celular de um membro cria sozinho é provisório: cede a qualquer snapshot vindo do servidor, mesmo perdendo no desempate pelo conteúdo. A data/hora do fechamento é só local e não sincroniza.
   - UX do compartilhamento (fase 5, 09/12/2026): a tela Compartilhamento abre por um card no topo do Plano. Entrar em um orçamento SUBSTITUI os dados do aparelho pelos do orçamento (aviso claro, atalho para exportar backup antes e confirmação). O convite só é oferecido por QR, presencialmente (ele leva a chave: não há botão de enviar por mensagem; vale 10 minutos, uma vez, e some da memória ao fechar a tela). O código de recuperação aparece uma única vez, com botão de copiar, e só se sai da tela depois de marcar "Guardei o código". Membros veem o plano OFICIAL; editar vira proposta ("Proposta enviada ao dono"), listada em "Suas propostas" (aguardando, aprovada ou recusada; "Cancelar" e "OK" apagam a proposta). Num item novo o membro informa nome e valor juntos, já que o item só existe depois da aprovação. O dono vê "Propostas pendentes" no Plano (com quem propôs e aviso se o item mudou depois) e um ponto na aba Plano. Mudar só a posição de itens (remover um item reordena os de baixo) não gera proposta. Conflitos aparecem como um banner no topo da tela Mês ("N conflitos resolvidos na sincronização"), com a lista do que ficou e do que perdeu, e "Desfazer" (só quando ainda vale) ou "Dispensar".
9. Categorias fixas revistas (decidido em 09/12/2026): a categoria "Variáveis" sai e entra "Reembolsáveis" (fora das contas; ver revisão abaixo). Os lançamentos de "Variáveis" passam para "Genérico", e o previsto de "Variáveis" é somado ao de "Genérico", para a projeção não mudar. Vale para o plano atual, para os snapshots de meses fechados e para backups antigos importados. Os casos de referência do protótipo (que ainda tem "Variáveis" com previsto 0) não mudam.
   Revisto em 09/12/2026: Reembolsáveis tem id fixo `reimbursable` (como o Desfrute) e NÃO entra em nenhuma conta: fica fora das variáveis (regra 8), do capital de giro usado (regra 11), do uso do cartão (regra 10) e da margem; o previsto dela não entra na projeção (regra 13) e não é editável. Ela aparece em "Variáveis no mês" com total e quantidade de lançamentos, marcada "a cobrar, fora da conta", para saber quanto cobrar no fim do mês.
10. PJ como fluxo separado (decidido em 27/12/2026). A PJ é opcional e tem contas próprias: moeda principal única (Euro, Dólar ou Real), cascata, caixa e linha do tempo. PJ e PF não se misturam nos cálculos. Cotações são inteiros em décimos de milésimo (6,0500 = 60.500). Mês fechado usa sempre a soma das entradas, nunca a receita prevista. Toda estimativa usa a cotação prevista, que no mês aberto acompanha as retiradas e os pagamentos (revisto em 27/12/2026: primeiro valia a última cotação informada no mês, depois só a do plano; nova revisão em 27/12/2026, porque o usuário quer a cotação acompanhando as transações, visível no campo). Troca de moeda só em mês vazio. O backup leva a PJ desde a v4 (item 4). A PJ sincroniza como o PF (item 8). Fora de escopo: conversão automática de câmbio, mais de uma moeda de conta ao mesmo tempo, custo numa terceira moeda e lançamento automático entre PJ e PF. A Projeção ganha meses fechados e rolagem (item 13).
