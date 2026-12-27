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
| Receita completa | incomeComplete |
| Entrada (nota) | BusinessIncomeEntry |
| Cotação da nota | noteRate |
| Cotação de referência | referenceRate |
| Alíquota do imposto sobre as notas | taxBasisPointsOfNotes |
| Imposto | TAX_ID |
| Pró-labore bruto | grossProLabore |
| INSS | INSS_ID |
| Dízimo | TITHE_ID, titheEnabled |
| Custo (operacional ou eletivo) | BusinessCost |
| Custos operacionais | operationalCosts |
| Custos eletivos | electiveCosts |
| Pagamento (de um item da PJ) | BusinessPayment |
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
- Categorias de variáveis iniciais: Alimentação básica, Alimentação supérflua, Combustível, Variáveis, Genérico. Existe ainda a categoria especial Desfrute (não é variável).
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
13. Projeção: 12 meses a partir do mês aberto. Mês 0 usa o realizado; os demais usam o previsto. Variáveis previstos começam em 0, como na planilha original. Desde a decisão 8, a tela mostra também os meses fechados antes do aberto (com o que aconteceu, pelo snapshot de cada um), com rolagem: 6 meses visíveis, setas ‹ e › andando 6 meses, e botão "Voltar para o mês atual" quando ele sai da tela. A PJ usa a mesma tela, com a linha do tempo da PJ (seção PJ).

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
- Remover um custo apaga o pagamento dele só no mês editado (aberto ou fechado). Imposto, INSS e dízimo nunca são apagados assim.

Cascata do mês (tudo na moeda da conta; imposto e INSS nascem em real):
1. Receita: no mês aberto, a prevista até marcar "receita completa" com pelo menos uma entrada; depois, a soma das entradas. Mês fechado: sempre a soma das entradas. Mês futuro: a prevista.
2. Notas em real: soma de cada entrada convertida pela cotação da própria nota.
3. Imposto: alíquota × notas em real, arredondado meio para cima.
4. INSS: alíquota × pró-labore bruto.
5. Operacionais: imposto, INSS e custos operacionais. Cada item vale o pagamento do mês se foi pago; senão, o previsto. Imposto e INSS, em real, viram moeda da conta pela cotação de referência.
6. Sobra após operacionais = receita − operacionais.
7. Dízimo = 10% da sobra após operacionais (zero se ela for negativa), se ligado.
8. Sobra após dízimo = sobra após operacionais − dízimo.
9. Eletivos: pago ou previsto.
10. Disponível = sobra após dízimo − eletivos.
11. Sobra do mês = disponível − retiradas do mês. Vai para o caixa; negativa sai do caixa.

Cotação de referência (converte o que não foi pago e o que está em real):
- Conta em real: não há conversão.
- Senão, a cotação mais recente informada no mês, entre as conversões (retiradas e pagamentos: valor em real ÷ valor da conta) e as cotações das notas. Na mesma data, conversão vence nota. Sem nenhuma, vale a cotação prevista do plano.
- Se a referência for zero e houver custo em real sem pagamento, a tela avisa que falta a cotação e os totais ficam incompletos.

Caixa:
- Caixa que veio = caixa inicial + sobras de todos os meses anteriores da mesma moeda. Meses de outra moeda não entram.
- Caixa previsto no fim do mês = caixa que veio + sobra do mês.

Linha do tempo (Projeção da PJ):
- Os meses fechados da moeda atual, o mês aberto e os 11 seguintes, com o caixa acumulado a partir do caixa inicial.
- Meses futuros usam o plano aberto e a cotação de referência do mês aberto, e supõem que você não distribui mais nada.
- Meses fechados usam o próprio snapshot.

Virada:
- Com a PJ ligada, ao virar o mês, o mês aberto fecha com um snapshot do plano atual e o novo mês abre (mesma regra do PF, item 1). Meses fechados seguem editáveis: entradas, retiradas, pagamentos, "receita completa" e o plano do mês, que altera só o snapshot dele.

Ligar e desligar:
- Primeira vez: cria a PJ zerada (plano padrão, caixa inicial 0) com o mês de hoje como aberto.
- Desligar: só muda a flag. Nada é apagado.
- Ligar de novo meses depois: se o mês aberto guardado tem entrada, retirada ou pagamento, ele fecha com snapshot; se não tem, não fecha. Os meses intermediários não geram snapshot, e o mês de hoje abre. Motivo: com a PJ desligada, nenhum custo entra no caixa.

Troca de moeda:
- Só no mês aberto e só se ele não tem entradas, retiradas nem pagamentos. Senão, o app recusa e pede um mês sem lançamentos.
- Para real: custos e receita prevista são convertidos pela última cotação do mês aberto. Se não houver cotação, o app pede a prevista antes.
- De real para outra moeda: os custos continuam em real, e a receita prevista e a cotação zeram. Informe de novo.
- Entre moedas estrangeiras: os números ficam e você revisa. A cotação prevista zera.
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
4. Backup v1: exportar/importar JSON com schemaVersion e UUIDs pelo seletor de arquivos do Android; importar faz upsert por id (não duplica). JSON com kotlinx.serialization. Importar substitui o plano e mescla o resto (lançamentos, entradas, pagamentos, marcações, meses fechados) por id/chave; o que só existe no aparelho fica. Os itens do seed têm UUIDs determinísticos, então restaurar num aparelho novo não duplica. O snapshot de mês fechado guarda só o plano (formato do backup); os números são recalculados do snapshot + dados do mês, que ficam somente leitura. Desde a decisão 8, o backup está na v4 e leva também a PJ (campo `business`, opcional). Arquivo sem `business` não mexe na PJ do aparelho. Com `business`, substitui plano, ligada/desligada e caixa inicial, mescla o resto por id ou chave e importa meses fechados só se forem anteriores ao mês aberto. Se o aparelho não tem PJ, o mês aberto vem do arquivo; se tem, fica o do aparelho. v1 a v3 continuam aceitos.
5. Percentual da oferta guardado em pontos-base (200 = 2%) sobre a receita, para não usar ponto flutuante. Arredondamento meio-para-cima, como Math.round.
6. Dia de fechamento (decidido em 31/10/2026; exemplo usado abaixo: fechamento no dia 2). O plano tem `closingDay` (1 a 28; vazio = fim do mês, mês do calendário). O MÊS INTEIRO segue esse período (cartão, dinheiro, entradas e contas): o dia de fechamento já pertence ao mês seguinte (a partir das 00:00). Com dia 2, "Outubro" vai de 02/10 a 01/11 (o nome é o do mês em que o período começa) e a virada acontece às 00:00 do dia 2. Dia 1 equivale ao mês do calendário. Cada mês usa o próprio dia: o período de m começa no dia seguinte ao fim de m−1 e termina na véspera do dia D de m+1. Mudar o dia vale só daqui para frente (o mês de transição fica mais longo ou mais curto, sem buraco). O primeiro mês do app começa no dia 1. Lançamentos com data fora do período do mês são recusados.
7. Conta dispensada (decidido em 03/11/2026): um fixo no extrato pode ser dispensado num mês (alguém pagou, crédito com a empresa etc.) sem sair do plano. Guardado por (mês, conta), como os pagamentos; dispensar apaga o pagamento do mês e pagar apaga a dispensa (se as duas existirem, vale o pago). No mês com realizado, o fixo dispensado vale 0 na regra 3, então o teto e a margem livre sobem pelo valor dele; meses futuros e a projeção seguem o previsto. Vale também para mês fechado. Só para fixos no extrato: Oferta e Reserva são alocações (regra 2), não contas. Sem motivo no MVP. Backup v3 leva as dispensas (billSkips); v1 e v2 continuam aceitos.
8. PJ como fluxo separado (decidido em 27/12/2026). A PJ é opcional e tem contas próprias: moeda principal única (Euro, Dólar ou Real), cascata, caixa e linha do tempo. PJ e PF não se misturam nos cálculos. Cotações são inteiros em décimos de milésimo (6,0500 = 60.500). Mês fechado usa sempre a soma das entradas, nunca a receita prevista. A cotação de referência segue a ordem e o desempate da seção PJ. Troca de moeda só em mês vazio. Backup v4 leva a PJ (item 4). Fora de escopo: conversão automática de câmbio, mais de uma moeda de conta ao mesmo tempo, custo numa terceira moeda e lançamento automático entre PJ e PF. A Projeção ganha meses fechados e rolagem (item 13).
