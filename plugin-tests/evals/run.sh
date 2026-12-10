#!/usr/bin/env bash
# Costs model usage on the runner's Claude account. Not part of CI.
set -euo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
root="$(cd "$here/../.." && pwd)"
program="$root/plugins/corral/skills/setup/scripts/CorralSetup.java"

model=()
cases=()
while [ $# -gt 0 ]; do
  case "$1" in
    --model) model=(--model "$2"); shift 2 ;;
    *) cases+=("$1"); shift ;;
  esac
done
if [ ${#cases[@]} -eq 0 ]; then
  for dir in "$here"/cases/*/; do cases+=("$(basename "$dir")"); done
fi

prop() { # file key
  { grep -E "^$2=" "$1" || true; } | head -n 1 | cut -d= -f2-
}

cd "$root"
./mvnw -q -B install -DskipTests -pl corral-sdk,corral-rules -am
corral_version="$(java "$program" version | sed -n 's/^version: //p')"

prepare() { # case -> prints the working directory
  local name="$1" dir
  dir="$(mktemp -d)/corral eval $name"
  mkdir -p "$dir"
  cp -R "$here/cases/$name/repo/." "$dir/"
  if [ -f "$dir/pom.xml" ]; then
    cp "$root/mvnw" "$root/mvnw.cmd" "$dir/"
    chmod +x "$dir/mvnw"
    mkdir -p "$dir/.mvn"
    cp -R "$root/.mvn/wrapper" "$dir/.mvn/wrapper"
  fi
  if [ -f "$dir/settings.gradle" ] || [ -f "$dir/settings.gradle.kts" ]; then
    cp -R "$root/plugin-tests/src/test/resources/gradle-wrapper/." "$dir/"
    chmod +x "$dir/gradlew"
  fi
  find "$dir" \( -name pom.xml -o -name '*.gradle' -o -name '*.gradle.kts' -o -name gradle.properties \) \
    -type f -not -path '*/.git/*' -print0 |
    while IFS= read -r -d '' file; do
      if grep -q '@CORRAL_VERSION@' "$file"; then
        sed "s/@CORRAL_VERSION@/$corral_version/g" "$file" > "$file.tmp" && mv "$file.tmp" "$file"
      fi
    done
  git -C "$dir" init -q
  git -C "$dir" add -A
  git -C "$dir" -c user.name=t -c user.email=t@t -c commit.gpgsign=false commit -q -m fixture
  printf '%s' "$dir"
}

failed=0
for name in "${cases[@]}"; do
  expect="$here/cases/$name/expect.properties"
  dir="$(prepare "$name")"
  transcript="$(dirname "$dir")/transcript.txt"
  (cd "$dir" && claude -p --plugin-dir "$root/plugins/corral" \
    --allowedTools "Bash Read Edit Write Glob Grep Skill" "${model[@]}" "$(cat "$here/prompt.md")" \
    > "$transcript") || true

  pass=1
  case "$(prop "$expect" outcome)" in
    setup)
      java "$program" check "$dir" --strict || pass=0
      unchanged="$(prop "$expect" unchanged)"
      if [ -n "$unchanged" ]; then
        IFS=, read -r -a paths <<< "$unchanged"
        for path in "${paths[@]}"; do
          git -C "$dir" diff --quiet HEAD -- "$path" || { echo "changed: $path"; pass=0; }
        done
      fi
      ;;
    stop)
      if git -C "$dir" status --porcelain | grep -E '[ /](pom\.xml|[^/]*\.gradle|[^/]*\.gradle\.kts)$' >/dev/null; then
        echo "build file changed"
        pass=0
      fi
      mention="$(prop "$expect" must-mention)"
      grep -qF -- "$mention" "$transcript" || { echo "transcript lacks: $mention"; pass=0; }
      ;;
    *)
      echo "unknown outcome in $expect"
      pass=0
      ;;
  esac

  if [ $pass -eq 1 ]; then echo "PASS $name $dir"; else echo "FAIL $name $dir"; failed=1; fi
done
exit $failed
