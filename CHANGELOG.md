# Changelog

All notable changes to this project will be documented in this file.

## [1.0.1]

### Changed

- Updated `ycsb-core` to 0.18.9. The launcher accepts `-m` / `--min` to run workloads A-D only.


## [1.0.0]

### Added

- Initial release of the Azure Cosmos DB YCSB client binding as a standalone project, ported from the
  `azurecosmos` binding in mminichino/YCSB and built on ycsb-core 0.18.8
- Point-read (`cosmos.mode=point`) and SQL-query (`cosmos.mode=sql`) read paths in a single binding
- Account key and Microsoft Entra ID (`DefaultAzureCredential`) authentication
- `RunPrep` / `RunClean` test hooks that create and drop the database container (replacing `run_cosmos.sh`)
- Partial-update (patch) and ETag-guarded replace update modes
- Bulk-operation insert batching via `batchsize`

### Changed

- Properties moved from the `azurecosmos.` prefix to `cosmos.`
- Scans are ordered by `id`; a missing record returns `NOT_FOUND` without retrying

### Fixed

- String field values are no longer returned with embedded JSON quotes
- Cosmos system properties are no longer returned as record fields

### Removed

- Nothing was removed in this release
