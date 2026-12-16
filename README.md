# Azure Cosmos DB YCSB 1.0.0
This package is a YCSB implementation to test Azure Cosmos DB (NoSQL API). It is based on YCSB core 0.18.8 and is a port of the `azurecosmos` binding from [mminichino/YCSB](https://github.com/mminichino/YCSB).

## Requirements
- Java 17 JRE or JDK
- Linux, macOS, or Windows load generator system (8 cores / 32GB RAM minimum recommended)
- An Azure Cosmos DB for NoSQL account (provisioned throughput, autoscale, or serverless)

## Quickstart

### 1. Set up YCSB
Download the distribution to begin testing.
```
curl -OLs https://github.com/mminichino/ycsb-cosmos/releases/download/v1.0.0/ycsb-cosmos-1.0.0.zip
```
```
unzip ycsb-cosmos-1.0.0.zip
```
```
cd ycsb-cosmos-1.0.0
```
Edit the `conf/db.properties` properties file to configure database settings.<br>
On Linux/macOS:
```
vi conf/db.properties
```
On Windows:
```
notepad conf\db.properties
```
To run all test scenarios:<br>
On Linux/macOS:
```
bin/ycsb-cosmos
```
On Windows:
```
bin\ycsb-cosmos.bat
```
To run a single scenario (for example Workload E):
```
bin/ycsb-cosmos -w e
```

Each scenario creates the container (`RunPrep`), loads `recordcount` records, runs the transaction phase, and
drops the container (`RunClean`).

## Authentication

**Account key** — set `cosmos.endpoint` and `cosmos.key` (or `COSMOS_ENDPOINT` / `COSMOS_KEY`).
Test setup drops and recreates the database container, and cleanup drops it.

**Microsoft Entra ID** — set `cosmos.endpoint` and leave `cosmos.key` unset (or set `cosmos.auth=entra`).
The client uses `DefaultAzureCredential`, which picks up `az login`, environment service principal settings
(`AZURE_CLIENT_ID`, `AZURE_TENANT_ID`, `AZURE_CLIENT_SECRET`), managed identity, and other standard sources.
The identity needs the *Cosmos DB Built-in Data Contributor* role on the account:
```
az cosmosdb sql role assignment create --account-name <account> --resource-group <rg> \
  --role-definition-name "Cosmos DB Built-in Data Contributor" \
  --principal-id <object id> --scope "/"
```
Entra ID data-plane access cannot create or delete databases or containers, so in this mode the database and
container must already exist (partition key path `/id`). Test setup and cleanup empty the container instead
of dropping it.

## Data model
- One document per record: `id` (the YCSB key) plus one string property per field (`field0` … `field{N-1}`)
- The container partition key path is `/id`
- Reads (`cosmos.mode=point`) are point reads by id and partition key
- Reads (`cosmos.mode=sql`) are `SELECT ... FROM c WHERE c.id = @key` queries scoped to the key's partition
- Updates patch only the supplied fields (`cosmos.update.mode=patch`), or read and replace the document
  guarded by its ETag (`cosmos.update.mode=replace`, the original YCSB Cosmos behavior)
- Scans are `SELECT TOP n ... FROM c WHERE c.id >= @startkey ORDER BY c.id` cross-partition queries
- Cosmos system properties (`_rid`, `_etag`, ...) are not returned to the workload

## Cosmos DB Configuration Parameters

- `cosmos.endpoint` — Account URI, e.g. `https://<account>.documents.azure.com:443/` (required)
- `cosmos.key` — Account primary key; when unset Entra ID is used
- `cosmos.auth` — `key` or `entra`; defaults to `key` when `cosmos.key` is set, otherwise `entra`
- `cosmos.database` — Database name (default: `ycsb`)
- `cosmos.container` — Container name (default: the workload `table` property, `usertable`)
- `cosmos.mode` — Read path: `point` (default) or `sql`
- `cosmos.upsert` — Use upsert for inserts; when `false`, inserting an existing id fails (default: `true`)
- `cosmos.update.mode` — `patch` (default; partial update, falls back to replace above 10 fields) or `replace`
- `cosmos.gateway` — Use gateway connection mode instead of direct mode (default: `false`)
- `cosmos.consistency` — `STRONG`, `BOUNDED_STALENESS`, `SESSION`, `CONSISTENT_PREFIX`, or `EVENTUAL` (default: `SESSION`)
- `cosmos.preferredRegions` — Comma-separated preferred read regions
- `cosmos.userAgent` — User agent suffix (default: `cosmos-ycsb`)
- `cosmos.contentResponseOnWrite` — Ask the service to return the document on writes (default: `false`)
- `cosmos.retry.count` — Extra attempts for transient failures (429, 408, 410, 449, 500, 503) after the SDK's own retries (default: `3`)
- `cosmos.maxRetryAttemptsOnThrottledRequests` / `cosmos.maxRetryWaitTimeInSeconds` — SDK throttling retry limits
- `cosmos.direct.maxConnectionsPerEndpoint` / `cosmos.direct.idleConnectionTimeoutInSeconds` — Direct mode connection tuning
- `cosmos.gateway.maxConnectionPoolSize` / `cosmos.gateway.idleConnectionTimeoutInSeconds` — Gateway mode connection tuning
- `cosmos.query.maxDegreeOfParallelism` / `cosmos.query.maxBufferedItemCount` / `cosmos.query.preferredPageSize` — Scan and SQL query tuning
- `cosmos.throughput` — Container throughput in RU/s for test setup; leave unset for serverless accounts or database-shared throughput
- `cosmos.throughput.mode` — `manual` (default) or `autoscale` (`cosmos.throughput` is then the maximum RU/s)
- `cosmos.cleanup.dropDatabase` — Also drop the database during cleanup (default: `false`)
- `cosmos.debug` — Override logging to DEBUG level for this binding (`true` / `false`, default: `false`)
- `batchsize` — Insert batch size during load; values above 1 use Cosmos bulk operations (default: `1`)

Settings are resolved in this order (highest wins): JVM system property (`-Dcosmos.mode=sql`), environment
variable (`COSMOS_ENDPOINT`, `COSMOS_KEY`, `COSMOS_AUTH`, `COSMOS_DATABASE`, `COSMOS_CONTAINER`), `db.properties`.

## Differences from the original `azurecosmos` binding
- Standalone project on ycsb-core (`com.codelry.util.ycsb`), run with `RunBenchmark`; no YCSB `bin/ycsb` launcher
- Properties use the `cosmos.` prefix (`azurecosmos.uri` → `cosmos.endpoint`, `azurecosmos.primaryKey` → `cosmos.key`,
  `azurecosmos.useUpsert` → `cosmos.upsert`, `azurecosmos.useGateway` → `cosmos.gateway`, and so on)
- `AzureCosmosClient` and `AzureCosmosSQLClient` are merged into one binding selected by `cosmos.mode`
- Database and container creation moved from `run_cosmos.sh` (Azure CLI) into the `test.setup` / `test.clean` hooks
- Entra ID authentication; partial-update patching; bulk insert batching; ordered scans
- A missing record returns `NOT_FOUND` immediately instead of being retried; only transient errors are retried

## Building and testing
```
./gradlew build
./gradlew installDist
```
Tests that need a live account are skipped unless `COSMOS_ENDPOINT` is set (Gradle loads `.env`):
```
COSMOS_ENDPOINT=https://<account>.documents.azure.com:443/
COSMOS_KEY=<primary key>
```
Without `COSMOS_KEY` the tests authenticate with Entra ID. Run them with `./gradlew test`.
