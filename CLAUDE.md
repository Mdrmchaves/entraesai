# Entra&Sai (Android)
Entra&Sai: app Android nativo (Kotlin + Jetpack Compose) de orçamento mensal por alocação de renda, 100% local.
Não é app de saldo bancário. Sem conta, sem backend, sem nuvem, custo zero. Uso pessoal: PF (fluxo principal) e PJ opcional (fluxo separado, ligado e desligado no Plano).

## Fonte de verdade
- Regras e dados: docs/dominio.md
- Comportamento e telas: docs/prototipo/index.html (protótipo web que já funciona)
- Cálculos de referência: docs/prototipo/check.js (rode `node docs/prototipo/check.js docs/prototipo/index.html` para ver os números esperados)

## Stack e comandos
- Kotlin, Jetpack Compose (Material 3), Room (SQLite), ViewModel + StateFlow, Navigation Compose.
- Módulos: :domain (Kotlin/JVM puro, sem Android) e :app (UI, Room, repositórios).
- Build: ./gradlew assembleDebug | Testes: ./gradlew :domain:test | Instalar: ./gradlew installDebug
- Testar no celular físico via adb (sem emulador, a menos que eu peça).

## Convenções
- Nome exibido (ícone, UI): Entra&Sai. Em strings.xml o "&" vai como &amp;. Identificadores técnicos sem "&": applicationId sugerido `entraesai` (confirme o prefixo comigo antes de fixar), repositório e pastas `entraesai`. Não publicar em loja sem eu pedir.
- Identificadores em inglês; textos de UI e docs em pt-BR; glossário PT↔EN em docs/dominio.md.
- Dinheiro SEMPRE em centavos (Long). Nunca Float/Double. Formatar com Locale pt-BR só na UI.
- Regras de cálculo só em :domain, com testes unitários. Nada de regra dentro de Composable ou DAO.
- IDs UUID. Datas como LocalDate / YearMonth.

## Regras invioláveis
- Cálculo do mês aberto usa o REALIZADO quando existe; meses futuros usam o PREVISTO.
- Gasto de Desfrute nunca entra no teto do cartão nem na margem livre.
- Fatura do cartão NÃO é lançamento (a compra é).
- Percentual sempre declara a base (a oferta é % da receita).
- Sem autenticação, sem rede, sem analytics.
- PJ e PF não se misturam nos cálculos: cada uma tem suas regras e seus números.
- Na PJ, o realizado de mês fechado nunca usa receita prevista.
- Cotação da PJ em inteiro (décimos de milésimo: 6,0500 = 60.500). Nada de ponto flutuante.

## Fora de escopo
Ações/investimentos, saldo bancário real, conversão automática de câmbio, mais de uma moeda de conta ao mesmo tempo, custo numa terceira moeda, lançamento automático entre PJ e PF, sincronização, média ponderada, importação de extrato.
