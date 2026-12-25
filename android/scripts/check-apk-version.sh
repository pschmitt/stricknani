#!/usr/bin/env bash
# Fails unless every APK carries the expected versionName and versionCode, as read from the built
# file with aapt2.

set -euo pipefail

usage() {
  echo "Usage: $(basename "$0") VERSION_NAME VERSION_CODE APK..."
}

find_aapt2() {
  local -a candidates
  mapfile -t candidates < <(printf '%s\n' "${ANDROID_HOME:?}"/build-tools/*/aapt2 | sort -V)
  echo "${candidates[-1]}"
}

main() {
  if [[ $# -lt 3 ]]
  then
    usage >&2
    return 2
  fi

  local want_name="$1"
  local want_code="$2"
  shift 2

  local aapt2
  aapt2="$(find_aapt2)"

  local apk badging name code rc=0
  for apk in "$@"
  do
    badging="$("$aapt2" dump badging "$apk" | sed -n '/^package:/p')"
    name="$(sed -n "s/.* versionName='\([^']*\)'.*/\1/p" <<< "$badging")"
    code="$(sed -n "s/.* versionCode='\([^']*\)'.*/\1/p" <<< "$badging")"

    if [[ "$name" != "$want_name" || "$code" != "$want_code" ]]
    then
      echo "::error::$apk: expected version $want_name ($want_code), got $name ($code)" >&2
      rc=1
    else
      echo "$apk: version $name ($code)"
    fi
  done

  return "$rc"
}

main "$@"
