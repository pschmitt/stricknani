#!/usr/bin/env bash
# Prints the Android versionCode of a version: major*1000000 + minor*1000 + patch.
# The only place with this formula: release.yaml (APKs and Play bundle) and app/build.gradle.kts
# call it. A leading "v" and a suffix such as "-3-gabcdef" are ignored, so the rolling "latest"
# build gets the code of the newest tag it contains (see docs/maintaining.md).

set -euo pipefail

usage() {
  echo "Usage: $(basename "$0") VERSION"
}

main() {
  if [[ $# -ne 1 ]]
  then
    usage >&2
    return 2
  fi

  if [[ ! "$1" =~ ^v?([0-9]+)\.([0-9]+)\.([0-9]+)([-+].*)?$ ]]
  then
    echo "Not a semantic version: $1" >&2
    return 1
  fi

  local major=$((10#${BASH_REMATCH[1]}))
  local minor=$((10#${BASH_REMATCH[2]}))
  local patch=$((10#${BASH_REMATCH[3]}))

  # A minor or patch of 1000 would collide with the next higher number.
  if (( minor > 999 || patch > 999 ))
  then
    echo "Minor and patch must be below 1000: $1" >&2
    return 1
  fi

  local code=$((major * 1000000 + minor * 1000 + patch))

  # 2100000000 is the highest code Google Play accepts; 0 is not a valid code.
  if (( code < 1 || code > 2100000000 ))
  then
    echo "versionCode $code is out of range: $1" >&2
    return 1
  fi

  echo "$code"
}

main "$@"
