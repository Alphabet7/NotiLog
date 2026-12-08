#!/usr/bin/env bash
# Fake Bambu printer on the CI host (the emulator reaches it at 10.0.2.2:8883).
openssl req -x509 -newkey rsa:2048 -nodes -keyout /tmp/fp-key.pem -out /tmp/fp-cert.pem -days 1 -subj /CN=fake 2>/dev/null
python3 scripts/fake_printer.py /tmp/fp-cert.pem /tmp/fp-key.pem > /tmp/fake_printer.log 2>&1 &
./scripts/smoke.sh; status=$?
./scripts/backtest.sh || status=1
./scripts/capture.sh || true
exit $status
