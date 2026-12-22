#!/bin/bash -eu
# Build Atheris fuzz target for Lucense's release manifest validator
compile_python_fuzzer "$SRC/Lucense/tools/fuzz_manifest.py" \
  --add-data "$SRC/Lucense/tools/verify-manifest.py:tools"
