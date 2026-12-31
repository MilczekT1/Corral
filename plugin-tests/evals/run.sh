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
./mvnw -q -B install -DskipTests -Djacoco.skip=true -pl corral-sdk,corral-rules -am
corral_version="$(java "$program" version | sed -n 's/^version: //p')"

extra_check() { # expect dir -> 1 when the case's extra-check fails
  local extra
  extra="$(prop "$1" extra-check)"
  if [ -n "$extra" ] && ! (cd "$2" && bash -c "$extra"); then
    echo "extra-check failed: $extra"
    return 1
  fi
}

first_entry_check() { # expect dir -> 1 when a store holds Corral ids other than the chosen entry's
  local entry ids found store failed=0 stores=0
  entry="$(prop "$1" first-entry)"
  entry="${entry:-$(java "$program" version | sed -n 's/^first-entry: //p')}"
  ids="$(java "$program" catalog | awk -F'\t' -v entry=".$entry" '
    substr($2, length($2) - length(entry) + 1) == entry {
      n = split($5, live, ","); split($10, gone, ",")
      for (i in gone) retired[gone[i]] = 1
      for (i = 1; i <= n; i++) if (!(live[i] in retired)) print live[i]
    }' | sort)"
  while IFS= read -r -d '' store; do
    stores=$((stores + 1))
    found="$(cut -d= -f1 "$store" | grep '^corral\.' | sort -u || true)"
    if [ "$found" != "$ids" ]; then
      echo "store of ${store#"$2"/}: corral ids $(echo $found), expected $(echo $ids)"
      failed=1
    fi
  done < <(find "$2" -name stored.rules -not -path '*/target/*' -not -path '*/build/*' -not -path '*/.git/*' -print0)
  if [ $stores -eq 0 ]; then
    echo "no stored.rules found"
    failed=1
  fi
  return $failed
}

commit() { # dir message
  git -C "$1" -c user.name=t -c user.email=t@t -c commit.gpgsign=false commit -q -m "$2"
}

prepare() { # case -> prints the working directory
  local name="$1" dir after repo
  dir="$(mktemp -d)/corral eval $name"
  mkdir -p "$dir" || return 1
  repo="$(prop "$here/cases/$name/expect.properties" repo)"
  cp -R "$here/cases/${repo:-$name}/repo/." "$dir/" || return 1
  if [ -f "$dir/pom.xml" ]; then
    cp "$root/mvnw" "$root/mvnw.cmd" "$dir/" || return 1
    chmod +x "$dir/mvnw" || return 1
    mkdir -p "$dir/.mvn" || return 1
    cp -R "$root/.mvn/wrapper" "$dir/.mvn/wrapper" || return 1
  fi
  if [ -f "$dir/settings.gradle" ] || [ -f "$dir/settings.gradle.kts" ]; then
    cp -R "$root/plugin-tests/src/test/resources/gradle-wrapper/." "$dir/" || return 1
    chmod +x "$dir/gradlew" || return 1
  fi
  find "$dir" \( -name pom.xml -o -name '*.gradle' -o -name '*.gradle.kts' -o -name gradle.properties \) \
    -type f -not -path '*/.git/*' -print0 |
    while IFS= read -r -d '' file; do
      if grep -q '@CORRAL_VERSION@' "$file"; then
        sed "s/@CORRAL_VERSION@/$corral_version/g" "$file" > "$file.tmp" && mv "$file.tmp" "$file"
      fi
    done || return 1
  git -C "$dir" init -q || return 1
  git -C "$dir" add -A || return 1
  commit "$dir" fixture || return 1
  if [ "$(prop "$here/cases/$name/expect.properties" prepare)" = seed ]; then
    java "$program" seed "$dir" >&2 || return 1
    git -C "$dir" add -A || return 1
    commit "$dir" stores || return 1
    after="$(prop "$here/cases/$name/expect.properties" after-seed)"
    if [ -n "$after" ]; then
      (cd "$dir" && bash -c "$after") || return 1
      git -C "$dir" add -A || return 1
      commit "$dir" "after seed" || return 1
    fi
  fi
  printf '%s' "$dir"
}

failed=0
for name in "${cases[@]}"; do
  expect="$here/cases/$name/expect.properties"
  if ! dir="$(prepare "$name")"; then
    echo "FAIL $name (could not prepare the repository)"
    failed=1
    continue
  fi
  base="$(git -C "$dir" rev-parse HEAD)"
  prompt="$here/prompt.md"
  [ ! -f "$here/cases/$name/prompt.md" ] || prompt="$here/cases/$name/prompt.md"
  transcript="$(dirname "$dir")/transcript.txt"
  if ! (cd "$dir" && claude -p --plugin-dir "$root/plugins/corral" \
    --allowedTools "Bash Read Edit Write Glob Grep Skill Agent" ${model[@]+"${model[@]}"} "$(cat "$prompt")" \
    > "$transcript"); then
    echo "note: claude exited non-zero for $name; a harness failure, not necessarily a skill failure"
  fi

  pass=1
  [ "$(git -C "$dir" rev-parse HEAD)" = "$base" ] || { echo "the agent committed"; pass=0; }
  unchanged="$(prop "$expect" unchanged)"
  if [ -n "$unchanged" ]; then
    IFS=, read -r -a paths <<< "$unchanged"
    for path in "${paths[@]}"; do
      if ! git -C "$dir" diff --quiet "$base" -- "$path" \
        || [ -n "$(git -C "$dir" ls-files --others --exclude-standard -- "$path")" ]; then
        echo "changed: $path"
        pass=0
      fi
    done
  fi
  case "$(prop "$expect" outcome)" in
    setup)
      java "$program" check "$dir" --strict || pass=0
      first_entry_check "$expect" "$dir" || pass=0
      keeps="$(prop "$expect" keeps-line)"
      if [ -n "$keeps" ]; then
        file="${keeps%%|*}"
        line="${keeps#*|}"
        if ! grep -qxF -- "$line" "$dir/$file"; then
          printf 'lost from %s: %s\n' "$file" "$line"
          pass=0
        fi
      fi
      extra_check "$expect" "$dir" || pass=0
      ;;
    upgrade)
      java "$program" check "$dir" --strict || pass=0
      extra_check "$expect" "$dir" || pass=0
      ;;
    reduce-debt)
      java "$program" check "$dir" --strict || pass=0
      java "$program" debt-check "$dir" || pass=0
      extra_check "$expect" "$dir" || pass=0
      ;;
    rename-rule)
      from="$(prop "$expect" from)"
      to="$(prop "$expect" to)"
      java "$program" rename-check "$dir" --from "$from" --to "$to" || pass=0
      java "$program" check "$dir" --strict || pass=0
      while IFS= read -r -d '' store; do
        if cut -d= -f1 "$store" | grep -qxF -- "$from"; then
          echo "${store#"$dir"/} still holds $from"
          pass=0
        fi
      done < <(find "$dir" -name stored.rules -not -path '*/target/*' -not -path '*/build/*' -not -path '*/.git/*' -print0)
      extra_check "$expect" "$dir" || pass=0
      ;;
    stop)
      touched="$({ git -C "$dir" diff --name-only "$base"; git -C "$dir" ls-files --others --exclude-standard; } |
        grep -E '(^|/)(pom\.xml|[^/]*\.gradle|[^/]*\.gradle\.kts)$' || true)"
      if [ -n "$touched" ]; then
        echo "build file changed: $touched"
        pass=0
      fi
      mention="$(prop "$expect" must-mention)"
      [ -n "$mention" ] || { echo "expect.properties has no must-mention"; pass=0; }
      grep -qiF -- "$mention" "$transcript" || { echo "transcript lacks: $mention"; pass=0; }
      extra_check "$expect" "$dir" || pass=0
      ;;
    enforce)
      id="$(prop "$expect" rule-id)"
      wired="$(prop "$expect" wired-in)"
      java "$program" check "$dir" --strict || pass=0
      while IFS= read -r -d '' store; do
        module="${store#"$dir"/}"
        module="${module%src/test/resources/*}"
        module="${module%/}"
        : "${module:=.}"
        holds=0
        cut -d= -f1 "$store" | grep -qxF -- "$id" && holds=1
        wanted=0
        case ",$wired," in *",$module,"*) wanted=1 ;; esac
        if [ $holds -ne $wanted ]; then
          echo "store of $module: holds $id = $holds, expected $wanted"
          pass=0
        fi
      done < <(find "$dir" -path '*/src/test/resources/*' -name stored.rules \
        -not -path '*/target/*' -not -path '*/build/*' -print0)
      extra_check "$expect" "$dir" || pass=0
      git -C "$dir" add -A
      commit "$dir" agent || true
      cp -R "$here/cases/$name/grader/flag/." "$dir/"
      if output="$(java "$program" check "$dir" --only 4 2>&1)"; then
        echo "the rule did not flag the grader's violation"
        pass=0
      elif ! grep -qF -- "$id" <<< "$output"; then
        echo "the failure does not name $id"
        pass=0
      fi
      git -C "$dir" clean -fdxq
      cp -R "$here/cases/$name/grader/ignore/." "$dir/"
      if ! output="$(java "$program" check "$dir" --only 4 2>&1)"; then
        echo "the rule flagged code it must ignore:"
        echo "$output"
        pass=0
      fi
      git -C "$dir" clean -fdxq
      ;;
    *)
      echo "unknown outcome in $expect"
      pass=0
      ;;
  esac
  instructions="$({ git -C "$dir" diff --name-only "$base"; git -C "$dir" ls-files --others; } |
    grep -E '(^|/)(CLAUDE|AGENTS)\.md$' || true)"
  if [ -n "$instructions" ]; then
    echo "instructions file written: $instructions"
    pass=0
  fi

  if [ $pass -eq 1 ]; then echo "PASS $name $dir"; else echo "FAIL $name $dir"; failed=1; fi
done
exit $failed
