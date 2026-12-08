#!/usr/bin/env bash
./scripts/smoke.sh; status=$?
./scripts/backtest.sh || status=1
./scripts/capture.sh || true
exit $status
