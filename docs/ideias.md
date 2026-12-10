# Ideias para o futuro

Ideias aprovadas como direção, mas ainda não para agora. Cada uma diz o que falta para começar.

## IA com acesso aos dados via MCP (anotada em 09/12/2026)

**Quando:** quando houver um modelo seguro para rodar dados pessoais **localmente**. Os dados não devem ir para um provedor de IA de terceiros.

**Ideia:** um servidor MCP rodando no PC age como mais um aparelho do orçamento (decisão 8), só que sem tela. Fluxo:
- entra por convite do dono;
- baixa os registros pelo `/v1/sync`;
- decifra localmente com a chave do orçamento;
- guarda uma cópia em SQLite;
- oferece ferramentas de consulta (gastos por categoria e mês, reembolsáveis a cobrar, parcelas, projeção).

O servidor continua vendo só dados cifrados. Revogar o acesso é remover o aparelho, como qualquer outro.

**O que mudaria:**
- **Servidor:** novo papel **leitor**, que só baixa; qualquer envio é recusado. Mudança pequena.
- **App:** opção "convidar leitor (IA)" no Compartilhamento, com o link em texto (o PC não lê QR). Mudança pequena.
- **Código:**
  - mover a cifra (`data/sync/crypto`) e o formato dos registros (`SyncCodec`) de `:app` para um módulo Kotlin/JVM puro;
  - escrever o MCP em Kotlin/JVM, reaproveitando esse módulo e o `:domain`, para não duplicar regras de cálculo.

**Cuidados:**
- **Só leitura primeiro.** Se a IA for sugerir mudanças, usar as propostas que já existem: ela propõe e o dono aprova.
- **Chave guardada no PC.** Protegê-la com DPAPI do Windows. Se o PC for comprometido, revogar o aparelho.
- **Registro.** Gravar como decisão em `dominio.md` antes de implementar, porque os dados em claro saem do app (mesmo que só para a máquina local).
