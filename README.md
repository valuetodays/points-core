# PointGrain

[简体中文](README.zh-CN.md) | English

Formerly `points-core`. Maven coordinates: `io.github.valuetodays:pointgrain:0.0.1-SNAPSHOT` (not published). Existing Java packages remain unchanged.

A business-oriented points ledger and cross-language behavioral specification, with a Java 25 / Maven / SQLite reference implementation.

This repository explores how independent business domains can use a common points engine without adding business-specific branches to the core ledger. The initial functional acceptance covers **Core, Marketing, Recharge and Referral**. It is not a payment gateway, a production service or a published/stable SDK.

## Features

| Domain | Implemented and tested |
| --- | --- |
| Core | Explicit accounts, precise fixed-unit balances, independent asset batches, validity and usage scopes, consumption, reservation, settlement/release, consumption refunds, grant revocation, expiry registration, history and ledger audit |
| Marketing | Versioned campaigns, trusted events, eligibility, fixed/proportional rewards, frequency and budget controls, independent fulfillment, correction and audit |
| Recharge | Package and order snapshots, trusted payment facts, permanent purchased points, independent marketing rewards, full external refund facts and original-batch correction |
| Referral | Direct invite relationships, registration and first-recharge eligibility, separate inviter/invitee rewards, first-recharge refund correction and traceability |

See the [complete feature inventory and boundaries](docs/features.md) and [four-domain functional acceptance](docs/acceptance/cross-domain.md) (Chinese).

## Quick start

Prerequisites: JDK 25, Maven 3.9.x or compatible later version, Git.

```bash
git clone https://github.com/valuetodays/pointgrain.git
cd pointgrain
mvn -B -ntp clean verify
```

The project uses separate SQLite databases in integration tests. The test suite creates temporary fixtures; it does not require a running payment provider, database server or application server. Surefire reports are in `target/surefire-reports/`.

To run the existing external-business examples or JSON scenario suite separately:

```bash
mvn -B -ntp -Dtest=ExternalBusinessContractTest test
mvn -B -ntp -Dtest=ScenarioRunnerTest test
```

For how to create an account, issue points, consume them, recover an original receipt and compose four independent domains, see the [developer integration guide](docs/developer-guide.md).

## Architecture

- `src/main/java/io/github/valuetodays/points/`: core domain, application services and infrastructure; separate `marketing`, `recharge` and `referral` packages in one Maven project.
- `src/test/java/`: domain, integration, fault-injection and concurrency tests.
- `scenarios/`: independently specified JSON business scenarios executed by the Java test runner.
- `docs/`: decisions, designs, experiments, acceptance evidence and developer documentation.

Business adapters own authentication, trusted facts, eligibility, payment and recovery orchestration. The core owns precision, asset allocation, account gates, idempotency and ledger consistency. A successful external monetary refund and subsequent points reversal are separate facts; insufficient original points cannot be collected from other batches or accounts automatically.

## Project status

The initial functional acceptance (DEC-01–77) includes 913 passing tests, zero failures/errors/skips at [Main CI #505](https://github.com/valuetodays/pointgrain/actions/runs/51932207494) on commit `e74f0d3ab661be8c275bdd21bb98cc9f99522808`. The Maven version is `0.0.1-SNAPSHOT`. This is a historical tested baseline, not a live badge or a release.

No actual payment/refund execution, withdrawable money, freely transferable points, debt, cross-database atomic transactions, reliable event delivery or production scheduling is provided. Membership, organization accounts and usage billing are demonstrated through core contract fixtures, not delivered as independent business modules.

## Documentation

- [What is PointGrain?](docs/pointgrain-introduction.md) · [198 business scenarios with executable test evidence](docs/pointgrain-business-scenarios.md) (Chinese)

- [Developer integration guide](docs/developer-guide.md) · [Chinese guide](docs/developer-guide.zh-CN.md)
- [Feature inventory](docs/features.md) (Chinese)
- [Core acceptance](docs/acceptance/core-v0.1.md) · [Marketing acceptance](docs/acceptance/marketing-mkt-07.md) · [Recharge acceptance](docs/acceptance/recharge-rch-06.md) · [Referral acceptance](docs/acceptance/referral-ref-05.md)
- [Cross-domain acceptance](docs/acceptance/cross-domain.md)
- [Scenario contract](docs/design/scenario-contract.md) · [Core integration contract](docs/design/core-integration-v0.1.md)
- [Decision baseline](docs/decisions/0001-baseline.md) · [Development progress](PROGRESS.md) · [Repository guidelines](AGENTS.md)

Most normative design and acceptance documents are currently written in Chinese.

## Development

DDD + BDD + TDD. Start with an agreed business scenario and a failing test; implement the smallest behavior and run the full regression suite. Do not use floating-point quantities or change the core for a specific business source. Keep scenario IDs, original receipts and CI evidence traceable. Read [AGENTS.md](AGENTS.md) before changing behavior.
