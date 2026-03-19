# HUSP-SP Top-K

Exact top-k high-utility sequential pattern miner with a small CLI wrapper for local benchmarking workflows.

## Layout

- `HUSP_SP_Algo.java`: core mining algorithm
- `HUSP_SP/HUSP_SP_CLI.java`: CLI entry point used by study harnesses
- `HUSP_SP/MemoryTracker.java`: optional memory tracking utility
- `scripts/build.sh`: compile sources into package-relative `.class` files

## Build

```bash
./scripts/build.sh
```

## CLI

```bash
java -cp . HUSP_SP.HUSP_SP_CLI \
  --input /absolute/path/to/SIGN.txt \
  --k 10 \
  --init-choice 0 \
  --output tmp/exact_SIGN_k10.txt
```

The CLI prints machine-readable result lines such as:

- `RESULT_PATTERNS_FILE=...`
- `RESULT_RUNTIME_SECONDS=...`
- `RESULT_MAX_MEMORY_MB=...`

Those lines are compatible with the exact-baseline parsing used by the Optuna study harnesses.
