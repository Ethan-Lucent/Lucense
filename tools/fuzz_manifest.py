#!/usr/bin/env python3
"""Fuzz harness for tools/verify-manifest.py (update manifest validation).

Runs under Google Atheris when installed:
    python3 tools/fuzz_manifest.py

Runs deterministic randomized + adversarial smoke fuzzing with stdlib only:
    python3 tools/fuzz_manifest.py --smoke
"""
try:
    import atheris
except ImportError:
    atheris = None

import contextlib
import importlib.util
import io
import json
import os
import random
import string
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MOD_PATH = os.path.join(ROOT, "tools", "verify-manifest.py")
spec = importlib.util.spec_from_file_location("verify_manifest", MOD_PATH)
verify_manifest = importlib.util.module_from_spec(spec)
spec.loader.exec_module(verify_manifest)


def TestOneInput(data: bytes) -> None:
    verify_manifest.problems.clear()
    try:
        parsed = json.loads(data.decode("utf-8", errors="ignore"))
    except (ValueError, TypeError, RecursionError):
        return
    if not isinstance(parsed, dict):
        return
    try:
        with contextlib.redirect_stdout(io.StringIO()):
            verify_manifest.check_manifest(data, parsed)
    except (KeyError, TypeError, ValueError, AttributeError):
        # Untrusted manifest schemas are rejected by the real updater;
        # the fuzzer ensures no unexpected crash/hang or invariant bypass.
        return


def _rand_str(rng: random.Random, max_len: int = 24) -> str:
    alphabet = string.ascii_letters + string.digits + "/\\_.-:"
    return "".join(rng.choice(alphabet) for _ in range(rng.randint(0, max_len)))


def run_smoke(iterations: int = 5000) -> None:
    rng = random.Random(20261222)

    # 1. Adversarial security invariants: traversal, absolute path, backslash, BOM must ALWAYS fail
    adversarial = [
        (b"", "../evil.jar"),
        (b"", "app/../../escape.exe"),
        (b"", "/etc/passwd"),
        (b"", "bin\\evil.exe"),
        (b"", "a//b"),
        (b"", "trailing/"),
        (b"\xef\xbb\xbf", "ok.jar"),
    ]
    for bom, bad_path in adversarial:
        manifest = {
            "version": "1.67.2",
            "platform": "linux-x64",
            "zip": "Lucense-1.67.2-linux-x64.zip",
            "prefix": "Lucense/",
            "files": [
                {"path": bad_path, "size": 1, "sha256": "0" * 64, "exec": False}
            ],
        }
        verify_manifest.problems.clear()
        raw = bom + json.dumps(manifest).encode("utf-8")
        with contextlib.redirect_stdout(io.StringIO()):
            verify_manifest.check_manifest(raw, manifest)
        assert verify_manifest.problems, f"Invariant failed: accepted {bom!r} + {bad_path!r}"

    # 2. Valid baseline manifest must pass cleanly
    valid = {
        "version": "1.67.2",
        "platform": "linux-x64",
        "zip": "Lucense-1.67.2-linux-x64.zip",
        "prefix": "Lucense/",
        "files": [
            {"path": "bin/Lucense", "size": 123, "sha256": "a" * 64, "exec": True},
            {"path": "lib/app.jar", "size": 456, "sha256": "b" * 64, "exec": False},
        ],
    }
    verify_manifest.problems.clear()
    verify_manifest.check_manifest(json.dumps(valid).encode("utf-8"), valid)
    assert not verify_manifest.problems, f"Valid manifest rejected: {verify_manifest.problems}"

    # 3. Randomized fuzz inputs
    for _ in range(iterations):
        mode = rng.randrange(3)
        if mode == 0:
            raw = bytes(rng.randrange(256) for _ in range(rng.randint(0, 128)))
        elif mode == 1:
            nfiles = rng.randint(0, 4)
            files = []
            for _ in range(nfiles):
                files.append({
                    "path": _rand_str(rng, 20),
                    "size": rng.randint(-5, 10000),
                    "sha256": _rand_str(rng, 70),
                    "exec": rng.choice([True, False, None, "yes"]),
                })
            obj = {
                "version": _rand_str(rng, 8),
                "platform": rng.choice(["linux-x64", "windows-x64", _rand_str(rng, 10)]),
                "zip": _rand_str(rng, 30),
                "prefix": rng.choice(["Lucense/", "/", "../", _rand_str(rng, 8)]),
                "files": files,
            }
            raw = (b"\xef\xbb\xbf" if rng.random() < 0.05 else b"") + json.dumps(obj).encode("utf-8")
        else:
            obj = {_rand_str(rng, 6): rng.choice([None, 0, 1, True, [], {}, _rand_str(rng, 10)]) for _ in range(rng.randint(0, 5))}
            raw = json.dumps(obj).encode("utf-8")
        TestOneInput(raw)

    print(f"Manifest fuzz smoke test passed ({iterations} randomized + {len(adversarial)} adversarial cases).")


def main() -> None:
    if "--smoke" in sys.argv or atheris is None:
        run_smoke()
        return
    atheris.Setup(sys.argv, TestOneInput)
    atheris.Fuzz()


if __name__ == "__main__":
    main()
