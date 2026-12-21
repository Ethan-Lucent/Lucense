#!/usr/bin/env bash
#
# Builds an Arch-based Linux package (lucense-<version>-1-x86_64.pkg.tar.zst)
# from an existing Lucense app image (desktop/build/compose/binaries/main/app/Lucense).
#
# Compatible with Arch Linux, CachyOS, EndeavourOS, Manjaro, Garuda, etc.
# Uses `makepkg` when available (Arch/CachyOS), or constructs a valid pacman
# .pkg.tar.zst archive using tar + zstd on non-Arch CI hosts (e.g. Ubuntu).
#
# Usage:
#   bash tools/package-arch.sh [image_dir] [out_dir] [version]

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
IMAGE_DIR="${1:-$ROOT/desktop/build/compose/binaries/main/app/Lucense}"
OUT_DIR="${2:-$ROOT/out}"
VERSION="${3:-$(grep '^lucenseVersion=' "$ROOT/gradle.properties" | cut -d= -f2 | tr -d '\r')}"
PKGREL="1"

if [ ! -d "$IMAGE_DIR" ] || [ ! -f "$IMAGE_DIR/bin/Lucense" ]; then
  echo "App image not found at $IMAGE_DIR (expected bin/Lucense)." >&2
  exit 1
fi
[ -n "$VERSION" ] || { echo "Version could not be determined." >&2; exit 1; }

IMAGE_DIR="$(cd "$IMAGE_DIR" && pwd)"
mkdir -p "$OUT_DIR"
OUT_DIR="$(cd "$OUT_DIR" && pwd)"
PKG_NAME="lucense-${VERSION}-${PKGREL}-x86_64.pkg.tar.zst"
OUT_PKG="$OUT_DIR/$PKG_NAME"
rm -f "$OUT_PKG"

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

stage_tree() {
  local pkgdir="$1"
  mkdir -p "$pkgdir/opt/lucense" "$pkgdir/usr/bin" "$pkgdir/usr/share/applications"
  cp -a "$IMAGE_DIR/." "$pkgdir/opt/lucense/"
  ln -s /opt/lucense/bin/Lucense "$pkgdir/usr/bin/lucense"
  install -Dm644 "$ROOT/packaging/arch/lucense-Lucense.desktop" \
    "$pkgdir/usr/share/applications/lucense-Lucense.desktop"

  local res_icons="$ROOT/desktop/src/main/resources/icons"
  for sz in 16 24 32 48 64 128 256; do
    if [ -f "$res_icons/lucense-$sz.png" ]; then
      install -Dm644 "$res_icons/lucense-$sz.png" \
        "$pkgdir/usr/share/icons/hicolor/${sz}x${sz}/apps/lucense.png"
    fi
  done
  if [ ! -f "$pkgdir/usr/share/icons/hicolor/256x256/apps/lucense.png" ] && [ -f "$IMAGE_DIR/lib/Lucense.png" ]; then
    install -Dm644 "$IMAGE_DIR/lib/Lucense.png" \
      "$pkgdir/usr/share/icons/hicolor/256x256/apps/lucense.png"
  fi
  local main_icon="$res_icons/lucense-256.png"
  if [ ! -f "$main_icon" ]; then
    main_icon="$IMAGE_DIR/lib/Lucense.png"
  fi
  if [ -n "$main_icon" ] && [ -f "$main_icon" ]; then
    install -Dm644 "$main_icon" "$pkgdir/usr/share/pixmaps/lucense.png"
    install -Dm644 "$main_icon" "$pkgdir/usr/share/icons/hicolor/512x512/apps/lucense.png"
  fi
}

if command -v makepkg >/dev/null 2>&1 && [ "$(id -u)" -ne 0 ]; then
  echo "== Building Arch package via makepkg ($PKG_NAME)"
  mkdir -p "$WORK/src/Lucense"
  cp -a "$IMAGE_DIR/." "$WORK/src/Lucense/"
  cp "$ROOT/packaging/arch/lucense-Lucense.desktop" "$WORK/lucense-Lucense.desktop"
  cp "$ROOT/packaging/arch/lucense.install" "$WORK/lucense.install"
  if [ -d "$ROOT/desktop/src/main/resources/icons" ]; then
    cp -a "$ROOT/desktop/src/main/resources/icons" "$WORK/src/icons"
  fi

  cat > "$WORK/PKGBUILD" <<EOF
pkgname=lucense
pkgver=${VERSION}
pkgrel=${PKGREL}
pkgdesc="Open-source, local-first music player with Hybrid Liquid Glass UI, DSP engine, synced lyrics, and MPRIS/StatusNotifier support"
arch=('x86_64')
url="https://github.com/Ethan-Lucent/Lucense"
license=('MIT' 'GPL-3.0-only')
depends=(
    'alsa-lib'
    'fontconfig'
    'freetype2'
    'hicolor-icon-theme'
    'libx11'
    'libxext'
    'libxi'
    'libxrender'
    'libxtst'
    'xdg-utils'
    'zlib'
)
optdepends=(
    'pipewire-pulse: recommended audio server and hotplug support'
    'polkit: elevation prompt for in-app updates when installed under /opt'
    'kdialog: native KDE Plasma file picker dialogs'
    'zenity: native GTK file picker dialogs'
    'playerctl: CLI MPRIS inspection and control'
    'onnxruntime-opt-cuda: NVIDIA CUDA GPU acceleration for AI Stem Splitter'
    'onnxruntime-rocm: AMD ROCm GPU acceleration for AI Stem Splitter'
)
options=('!strip' '!debug')
install=lucense.install
source=()

package() {
    install -dm755 "\${pkgdir}/opt/lucense"
    cp -a "\${srcdir}/Lucense/." "\${pkgdir}/opt/lucense/"
    install -dm755 "\${pkgdir}/usr/bin"
    ln -s /opt/lucense/bin/Lucense "\${pkgdir}/usr/bin/lucense"
    install -Dm644 "\${startdir}/lucense-Lucense.desktop" "\${pkgdir}/usr/share/applications/lucense-Lucense.desktop"
    for sz in 16 24 32 48 64 128 256; do
        if [[ -f "\${srcdir}/icons/lucense-\${sz}.png" ]]; then
            install -Dm644 "\${srcdir}/icons/lucense-\${sz}.png" "\${pkgdir}/usr/share/icons/hicolor/\${sz}x\${sz}/apps/lucense.png"
        fi
    done
    local main_icon="\${srcdir}/icons/lucense-256.png"
    if [[ ! -f "\${main_icon}" ]]; then
        main_icon="\${srcdir}/Lucense/lib/Lucense.png"
    fi
    if [[ -n "\${main_icon}" && -f "\${main_icon}" ]]; then
        if [[ ! -f "\${pkgdir}/usr/share/icons/hicolor/256x256/apps/lucense.png" ]]; then
            install -Dm644 "\${main_icon}" "\${pkgdir}/usr/share/icons/hicolor/256x256/apps/lucense.png"
        fi
        install -Dm644 "\${main_icon}" "\${pkgdir}/usr/share/icons/hicolor/512x512/apps/lucense.png"
        install -Dm644 "\${main_icon}" "\${pkgdir}/usr/share/pixmaps/lucense.png"
    fi
}
EOF
  (cd "$WORK" && PKGDEST="$OUT_DIR" PKGEXT=".pkg.tar.zst" makepkg --nodeps --noextract --skipinteg -f >/dev/null)
  [ -f "$OUT_PKG" ] || { echo "makepkg did not produce $OUT_PKG" >&2; exit 1; }
else
  echo "== Building Arch package via tar + zstd ($PKG_NAME)"
  command -v zstd >/dev/null 2>&1 || { echo "zstd is required to build .pkg.tar.zst." >&2; exit 1; }
  PKG_ROOT="$WORK/pkg"
  stage_tree "$PKG_ROOT"

  cp "$ROOT/packaging/arch/lucense.install" "$PKG_ROOT/.INSTALL"
  chmod 644 "$PKG_ROOT/.INSTALL"

  TOTAL_SIZE="$(du -sb "$PKG_ROOT" | awk '{print $1}')"
  BUILD_DATE="$(date +%s)"
  cat > "$PKG_ROOT/.PKGINFO" <<EOF
# Generated by tools/package-arch.sh
pkgname = lucense
pkgbase = lucense
xdata = pkgtype=pkg
pkgver = ${VERSION}-${PKGREL}
pkgdesc = Open-source, local-first music player with Hybrid Liquid Glass UI, DSP engine, synced lyrics, and MPRIS/StatusNotifier support
url = https://github.com/Ethan-Lucent/Lucense
builddate = ${BUILD_DATE}
packager = Lucense <lucense@users.noreply.github.com>
size = ${TOTAL_SIZE}
arch = x86_64
license = MIT
license = GPL-3.0-only
depend = alsa-lib
depend = fontconfig
depend = freetype2
depend = hicolor-icon-theme
depend = libx11
depend = libxext
depend = libxi
depend = libxrender
depend = libxtst
depend = xdg-utils
depend = zlib
optdepend = pipewire-pulse: recommended audio server and hotplug support
optdepend = polkit: elevation prompt for in-app updates when installed under /opt
optdepend = kdialog: native KDE Plasma file picker dialogs
optdepend = zenity: native GTK file picker dialogs
optdepend = playerctl: CLI MPRIS inspection and control
optdepend = onnxruntime-opt-cuda: NVIDIA CUDA GPU acceleration for AI Stem Splitter
optdepend = onnxruntime-rocm: AMD ROCm GPU acceleration for AI Stem Splitter
EOF

  # Generate a valid gzipped .MTREE manifest for pacman.
  python3 - "$PKG_ROOT" <<'PY'
import gzip, hashlib, os, stat, sys

root = sys.argv[1]
lines = ["#mtree", "/set type=file uid=0 gid=0 mode=644"]

def esc(s):
    return s.replace("\\", "\\\\").replace(" ", "\\040").replace("\t", "\\011").replace("\n", "\\012")

entries = []
for dirpath, dirnames, filenames in os.walk(root):
    dirnames.sort()
    filenames.sort()
    rel_dir = os.path.relpath(dirpath, root)
    if rel_dir != ".":
        st = os.lstat(dirpath)
        entries.append((rel_dir, st, "dir", None))
    for name in dirnames + filenames:
        full = os.path.join(dirpath, name)
        rel = os.path.relpath(full, root)
        st = os.lstat(full)
        if stat.S_ISLNK(st.st_mode):
            entries.append((rel, st, "link", os.readlink(full)))
        elif stat.S_ISREG(st.st_mode):
            entries.append((rel, st, "file", full))

for rel, st, kind, extra in entries:
    if rel == ".MTREE":
        continue
    mode = stat.S_IMODE(st.st_mode)
    mtime = int(st.st_mtime)
    p = "./" + esc(rel.replace(os.sep, "/"))
    if kind == "dir":
        lines.append(f"{p} time={mtime}.0 mode={mode:o} type=dir")
    elif kind == "link":
        lines.append(f"{p} time={mtime}.0 mode={mode:o} type=link link={esc(extra)}")
    else:
        h = hashlib.sha256()
        with open(extra, "rb") as f:
            for chunk in iter(lambda: f.read(1 << 20), b""):
                h.update(chunk)
        lines.append(f"{p} time={mtime}.0 size={st.st_size} mode={mode:o} sha256digest={h.hexdigest()}")

mtree_path = os.path.join(root, ".MTREE")
with gzip.GzipFile(mtree_path, "wb", mtime=0) as gz:
    gz.write(("\n".join(lines) + "\n").encode("utf-8"))
PY

  (
    cd "$PKG_ROOT"
    export LANG=C.UTF-8 LC_ALL=C.UTF-8
    # Metadata files (.PKGINFO, .INSTALL, .MTREE) first, then payload sorted cleanly.
    {
      printf '.PKGINFO\n.INSTALL\n.MTREE\n'
      find opt usr -mindepth 0 -print | LC_ALL=C sort
    } | tar --numeric-owner --owner=0 --group=0 --no-recursion -T - -cf - | zstd -T0 -19 -q -o "$OUT_PKG"
  )
fi

echo "Created Arch package: $OUT_PKG"
