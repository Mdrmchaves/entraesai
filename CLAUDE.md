# Entra&Sai (Android)
Entra&Sai: app Android nativo (Kotlin + Jetpack Compose) de orçamento mensal por alocação de renda, 100% local.
Não é app de saldo bancário. Sem conta, sem backend, sem nuvem, custo zero. Uso pessoal (PF).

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

## Fora de escopo
PJ, ações/investimentos, saldo bancário real, múltiplas moedas, sincronização, média ponderada, importação de extrato.
