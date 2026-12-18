#!/usr/bin/env bash

# Generates the Javadoc of a GA release and publishes it to the gh-pages branch (api/current).
# Must run from a checkout of the release tag.
# Milestones, release candidates, and versions older than the deployed one are skipped.
# Set DRY_RUN=true to commit locally without pushing.

set -euo pipefail

RELEASE_VERSION=${1:?"usage: $0 <release-version>"}
DEPLOY_DIRECTORY=api/current
VERSION_FILE=$DEPLOY_DIRECTORY/version.txt
JAVADOC_DIRECTORY=target/reports/apidocs

javadoc_version() {
  sed -n 's/.*<title>.*(RabbitMQ Java Client \(.*\) API)<\/title>.*/\1/p' "$1"
}

if [[ ! $RELEASE_VERSION =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
  echo "$RELEASE_VERSION is not a GA version, skipping Javadoc deployment"
  exit 0
fi

GH_PAGES_DIRECTORY=$(mktemp -d)
trap 'git worktree remove --force "$GH_PAGES_DIRECTORY"' EXIT
git fetch --depth=1 origin gh-pages
git worktree add --detach "$GH_PAGES_DIRECTORY" FETCH_HEAD

if [ -f "$GH_PAGES_DIRECTORY/$VERSION_FILE" ]; then
  DEPLOYED_VERSION=$(cat "$GH_PAGES_DIRECTORY/$VERSION_FILE")
else
  # deployments made before the version file was introduced
  DEPLOYED_VERSION=$(javadoc_version "$GH_PAGES_DIRECTORY/$DEPLOY_DIRECTORY/index.html")
fi

if [ -z "$DEPLOYED_VERSION" ]; then
  echo "Cannot determine the version of the deployed Javadoc, aborting"
  exit 1
fi

LATEST_VERSION=$(printf '%s\n%s\n' "$DEPLOYED_VERSION" "$RELEASE_VERSION" | sort -V | tail -n 1)
if [ "$LATEST_VERSION" != "$RELEASE_VERSION" ]; then
  echo "Deployed Javadoc ($DEPLOYED_VERSION) is more recent than $RELEASE_VERSION, skipping Javadoc deployment"
  exit 0
fi

make deps
./mvnw clean javadoc:javadoc -Dmaven.javadoc.failOnError=false -Dnotimestamp=true \
  --batch-mode --no-transfer-progress

GENERATED_VERSION=$(javadoc_version "$JAVADOC_DIRECTORY/index.html")
if [ "$GENERATED_VERSION" != "$RELEASE_VERSION" ]; then
  echo "Generated Javadoc version ($GENERATED_VERSION) does not match $RELEASE_VERSION, aborting"
  exit 1
fi

cp "$JAVADOC_DIRECTORY/element-list" "$JAVADOC_DIRECTORY/package-list"

rm -rf "${GH_PAGES_DIRECTORY:?}/$DEPLOY_DIRECTORY"
mkdir -p "$GH_PAGES_DIRECTORY/$DEPLOY_DIRECTORY"
cp -R "$JAVADOC_DIRECTORY/." "$GH_PAGES_DIRECTORY/$DEPLOY_DIRECTORY/"
echo "$RELEASE_VERSION" > "$GH_PAGES_DIRECTORY/$VERSION_FILE"

git -C "$GH_PAGES_DIRECTORY" add --all "$DEPLOY_DIRECTORY"
if git -C "$GH_PAGES_DIRECTORY" diff --cached --quiet; then
  echo "Javadoc for $RELEASE_VERSION already deployed"
  exit 0
fi
git -C "$GH_PAGES_DIRECTORY" commit --quiet -m "Add Javadoc for v$RELEASE_VERSION"

if [ "${DRY_RUN:-false}" = "true" ]; then
  echo "Dry run, not pushing:"
  git -C "$GH_PAGES_DIRECTORY" show --stat HEAD | tail -n 3
else
  git -C "$GH_PAGES_DIRECTORY" push origin HEAD:gh-pages
fi
