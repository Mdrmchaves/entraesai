# Entra&Sai

Offline-first Android app for monthly budgeting by **income allocation**, not a bank-balance tracker.
You plan where each month's income goes (giving, savings, a leisure envelope, a cash reserve, fixed bills,
card fixed costs, installments and variable categories). The app then shows your **free margin** and how much
of your credit card ceiling you have used, for the open month and a 12-month projection.

No account and no analytics. The app works fully offline and stores everything on the device. Optionally, two phones can
share the same data (personal and business) through your own Cloudflare Worker (`server/`), with end-to-end encryption.

The UI is in Brazilian Portuguese. The personal budget uses BRL only. The optional business account (PJ) has one
main currency (EUR, USD or BRL). The sample data that the app loads on first launch is fictitious.

## Features
- **Month**: free margin, card usage bar (fixed costs / installments / variables, warning at 80%), cash reserve,
  leisure envelope, income entries, bills checklist (pay with the actual amount, skip a bill for the month, overdue
  badge), installments, spending by category and a "how this number is calculated" breakdown.
- **Add**: expenses (card or cash/Pix) with a category suggestion based on the name, installment purchases,
  and editing an expense by tapping it in the list.
- **Projection**: margin chart and table with history. You can scroll back through closed months and forward through
  the next ones. The open month uses actuals and future months use the plan.
- **Plan**: edit the whole plan and the card closing day, plus JSON backup export/import.
- Navigate to closed months and edit them. Installments added to a closed month propagate forward.
- **Business account (PJ, optional)**: a separate flow, off until you turn it on in the Plan. It has its own main
  currency, monthly income with a forecast that you confirm later, a cascade of taxes, INSS, tithe and costs, a
  cash balance carried between months, an exchange rate that follows withdrawals and payments, withdrawals, a projection, backup and sync. It never mixes with the personal numbers.

## Stack
Kotlin · Jetpack Compose (Material 3) · Room (SQLite via KSP, exported schemas, migration tests) ·
ViewModel + StateFlow · Navigation Compose · kotlinx.serialization · JDK 21 toolchain · minSdk 26 (Android 8.0).

## Architecture decisions
- **Two modules.** `:domain` is pure Kotlin/JVM with no Android dependency and holds every calculation rule.
  `:app` holds the UI, Room and the repository. No business rules live in Composables or DAOs.
- **Money is always `Long` cents.** Percentages are basis points (200 = 2%) and all rounding is integer-only.
- **Actuals for the open month, plan for the future.** Each closed month keeps a snapshot of its own plan.
- **Installments use absolute dates** (first month + total count) instead of a relative "months left" counter.
- **Configurable closing day.** A budget "month" follows the card statement period (e.g. Oct 2 – Nov 1).
- **Versioned backup** (v6; v1 to v5 still accepted). Import is an upsert by UUID, and the seed uses
  deterministic UUIDs, so restoring a backup never duplicates items. v4 added the business account, v5 its skipped costs and v6 when its exchange rate was typed.
- **Personal and business are separate flows.** The business numbers never feed the personal budget, and the
  business exchange rates are stored as integers (ten-thousandths), like every other amount.

Domain rules, a PT↔EN glossary and dated decisions are in [`docs/dominio.md`](docs/dominio.md) (Portuguese).
The behaviour spec is a working single-file web prototype: [`docs/prototipo/index.html`](docs/prototipo/index.html).

## Getting started
Requirements: JDK 21, the Android SDK (compileSdk 37) and a device with USB debugging enabled.

```sh
./gradlew :domain:test                 # domain unit tests (JVM only)
./gradlew :app:testDebugUnitTest       # backup format tests
./gradlew assembleDebug
./gradlew installDebug                 # install on a connected device
./gradlew connectedDebugAndroidTest    # repository + Room migration tests (device required)
```

Reference numbers from the prototype, which the Kotlin tests reproduce:

```sh
node docs/prototipo/check.js docs/prototipo/index.html
```

## Status
Personal-use MVP (v0.6.0). The four personal screens work on a physical device.
Out of scope: bank sync, statement import, investments, automatic currency conversion, more than one account currency
at a time, a third currency for a cost, and automatic transfers between the business account and the personal budget.

## AI-assisted development
Built with Claude Code, following explicit project rules in [`CLAUDE.md`](CLAUDE.md) (single source of truth,
money in cents, rules only in `:domain`, no network) and an incremental, approval-gated plan in
[`PROMPT-inicial.md`](PROMPT-inicial.md).

## License
[MIT](LICENSE). IBM Plex fonts are under the SIL Open Font License ([`docs/OFL-IBM-Plex.txt`](docs/OFL-IBM-Plex.txt)).
