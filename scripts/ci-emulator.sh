#!/usr/bin/env bash
./scripts/smoke.sh; status=$?
./scripts/capture.sh || true
exit $status
