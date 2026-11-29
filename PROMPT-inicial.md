# Projeto: Entra&Sai, app Android de orçamento mensal (PF), nativo e local

Leia primeiro: CLAUDE.md, docs/dominio.md e docs/prototipo/index.html. O protótipo web já funciona e é a especificação de comportamento e de telas; docs/prototipo/check.js traz os cálculos de referência.

Objetivo: reimplementar o protótipo como app Android nativo (Kotlin + Jetpack Compose + Room). 100% local, sem conta, sem backend, custo zero. Sou dev .NET/Angular com pouca experiência em Android, então explique escolhas não óbvias de Kotlin/Android em uma linha.

## Primeira tarefa (não implemente telas ainda)
1. Entre em plan mode e verifique o ambiente (JDK, Android SDK, adb, celular conectado). Diga o que falta instalar, sem instalar nada sem eu aprovar.
2. Proponha o plano, incluindo sua recomendação para os 4 itens de "Em aberto" em docs/dominio.md. Espere minha decisão.
3. Depois de aprovado: crie o projeto "entraesai" (nome exibido: Entra&Sai; sugira um applicationId com base em `entraesai`, me pergunte o prefixo e não publique nada em loja) (Gradle Kotlin DSL, módulos :domain em Kotlin/JVM puro e :app), versões estáveis atuais (confirme as versões), git init e commits pequenos.
4. Porte as regras de cálculo para :domain com testes unitários que reproduzam TODOS os casos de referência de docs/dominio.md.
5. Pare e me mostre o resultado. Sem Room, sem telas nesta etapa.

## Depois (um passo por vez, cada um com minha aprovação)
Room + repositório + backup JSON, tela Mês, Lançar, Projeção, Plano. Rodar no meu celular físico via adb a cada etapa.

## Como trabalhar comigo
Seja direto e crítico: se o protótipo ou o doc tiver erro ou ambiguidade, diga antes de implementar. Pergunte em vez de assumir. Não adicione dependências, bibliotecas de DI ou camadas de arquitetura além do necessário.
