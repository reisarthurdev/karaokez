#!/usr/bin/env bash
# Imprime a tag mais nova do NewPipeExtractor (ex.: v0.27.1).
set -euo pipefail
git ls-remote --tags --refs https://github.com/TeamNewPipe/NewPipeExtractor.git \
  | awk '{print $2}' | sed 's#refs/tags/##' | grep -E '^v[0-9]+\.[0-9]+\.[0-9]+$' | sort -V | tail -1
