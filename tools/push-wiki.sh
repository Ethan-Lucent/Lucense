#!/usr/bin/env bash
set -euo pipefail

# Syncs wiki/*.md to GitHub's native Wiki repository (Ethan-Lucent/Lucense.wiki.git).
# Note: GitHub requires creating the very first page once via the web UI:
#   https://github.com/Ethan-Lucent/Lucense/wiki -> "Create the first page"

REPO_ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WIKI_SRC="$REPO_ROOT/wiki"
WIKI_URL="${WIKI_URL:-https://github.com/Ethan-Lucent/Lucense.wiki.git}"

if ! git ls-remote "$WIKI_URL" >/dev/null 2>&1; then
  echo "GitHub Wiki repository is not initialized yet: $WIKI_URL"
  echo "Initialize it once by opening:"
  echo "  https://github.com/Ethan-Lucent/Lucense/wiki"
  echo "and clicking 'Create the first page' -> 'Save Page', then re-run:"
  echo "  bash tools/push-wiki.sh"
  exit 1
fi

TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

git clone "$WIKI_URL" "$TMP_DIR/wiki"
rm -f "$TMP_DIR/wiki"/*.md
cp "$WIKI_SRC"/*.md "$TMP_DIR/wiki/"

cd "$TMP_DIR/wiki"
git add -A
if git diff --cached --quiet; then
  echo "GitHub Wiki is already up to date."
  exit 0
fi

git commit -m "docs: sync Lucense Wiki from repository wiki/"
git push origin HEAD
echo "Done! Wiki live at https://github.com/Ethan-Lucent/Lucense/wiki"
