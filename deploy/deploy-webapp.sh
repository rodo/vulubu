#!/usr/bin/env bash
# Installs a release of the web app on the server, or goes back to one already
# installed (docs/web-hosting.md § 6 and § 7).
#
#   deploy-webapp.sh 0.2.0
#
# Downloads vulubu-web-<version>.tar.gz from the GitHub release web-v<version>,
# checks its SHA-256, unpacks it into releases/<version>/, then switches the
# `current` symlink served by nginx (atomic: no request sees a half-copied folder).
# No nginx reload is needed.
set -euo pipefail

VERSION="${1:?usage: $0 <version>, e.g. 0.2.0}"
ROOT="${VULUBU_WEBAPP_ROOT:-/home/www-static/vulubu-webapp}"
REPOSITORY="${VULUBU_REPOSITORY:-rodo/vulubu}"

if [[ ! "$VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
    echo "Not a version: $VERSION (expected X.Y.Z)" >&2
    exit 1
fi

ARCHIVE="vulubu-web-$VERSION.tar.gz"
URL="https://github.com/$REPOSITORY/releases/download/web-v$VERSION"

cd "$ROOT"
mkdir -p releases

if [[ -d "releases/$VERSION" ]]; then
    echo "releases/$VERSION already installed"
else
    download="$(mktemp -d "$ROOT/.download-$VERSION.XXXXXX")"
    trap 'rm -rf "$download"' EXIT

    curl -fsSL -o "$download/$ARCHIVE" "$URL/$ARCHIVE"
    curl -fsSL -o "$download/$ARCHIVE.sha256" "$URL/$ARCHIVE.sha256"
    (cd "$download" && sha256sum --check --quiet "$ARCHIVE.sha256")

    mkdir "$download/files"
    tar -xzf "$download/$ARCHIVE" -C "$download/files"
    if [[ ! -f "$download/files/index.html" ]]; then
        echo "$ARCHIVE has no index.html: not installed" >&2
        exit 1
    fi
    chmod -R a+rX "$download/files"    # readable by nginx (www-data)
    mv "$download/files" "releases/$VERSION"
    echo "releases/$VERSION installed"
fi

previous="$(readlink current 2>/dev/null || true)"
ln -sfn "releases/$VERSION" current.new
mv -T current.new current
echo "current -> releases/$VERSION${previous:+ (was $previous)}"
