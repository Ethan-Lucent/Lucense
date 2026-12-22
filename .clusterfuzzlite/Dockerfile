# ClusterFuzzLite Python builder (Atheris & PyInstaller pre-installed; pinned by SHA-256 digest)
FROM gcr.io/oss-fuzz-base/base-builder-python@sha256:ed56c9585d45eaa8cd9bb3c42b0e4d622c2e56d7f87221a5efa238c93c5bf8b3
COPY --chown=65534:65534 . $SRC/Lucense
WORKDIR $SRC/Lucense
COPY --chown=65534:65534 .clusterfuzzlite/build.sh $SRC/
# Build-only image (not a long-running daemon)
HEALTHCHECK NONE
USER 65534:65534
