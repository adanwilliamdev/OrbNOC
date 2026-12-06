#!/bin/sh
# Fixa as actions de um workflow pelo SHA completo do commit.
#
# Uso:
#   sh ops/pin-actions.sh                 # reescreve .github/workflows/ci.yml (linhas com TODO(sha))
#   sh ops/pin-actions.sh --dry-run       # só mostra o que mudaria
#   sh ops/pin-actions.sh --check         # falha se sobrar "uses:" sem SHA (para o CI, depois de fixar)
#   sh ops/pin-actions.sh outro.yml       # outro arquivo
#
# Requer: gh (autenticado: `gh auth login`) e acesso à API do GitHub. O SHA vem da própria API
# (nada é inventado): a tag é resolvida em git/ref/tags/<tag>; se for uma tag anotada (type=tag),
# é desreferenciada até o commit. A linha vira:  uses: dono/repo@<sha> # <tag>
# Depois de fixadas, o Dependabot (github-actions) mantém SHA e comentário atualizados.
set -eu

MODE=apply
FILE=.github/workflows/ci.yml
for arg in "$@"; do
  case "$arg" in
    --dry-run) MODE=dry ;;
    --check) MODE=check ;;
    -h|--help) sed -n '2,13p' "$0"; exit 0 ;;
    *) FILE=$arg ;;
  esac
done
[ -f "$FILE" ] || { echo "arquivo não encontrado: $FILE" >&2; exit 2; }

if [ "$MODE" = check ]; then
  # "uses:" que não é local (./) nem referência por SHA de 40 hex
  bad=$(grep -nE '^[[:space:]-]*uses:[[:space:]]+[^./][^[:space:]]*@' "$FILE" \
        | grep -vE '@[0-9a-f]{40}([[:space:]]|$)' || true)
  if [ -n "$bad" ]; then
    echo "Actions sem pin por SHA em $FILE:" >&2
    echo "$bad" >&2
    exit 1
  fi
  echo "Todas as actions de $FILE estão fixadas por SHA."
  exit 0
fi

command -v gh >/dev/null 2>&1 || { echo "gh (GitHub CLI) é necessário" >&2; exit 2; }

resolve() { # $1=dono/repo  $2=tag  -> SHA do commit
  repo=$1; tag=$2
  ref=$(gh api "repos/$repo/git/ref/tags/$tag" --jq '.object.type + " " + .object.sha')
  type=${ref%% *}; sha=${ref#* }
  if [ "$type" = tag ]; then
    sha=$(gh api "repos/$repo/git/tags/$sha" --jq '.object.sha')
  fi
  case "$sha" in
    [0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f]*) [ ${#sha} -eq 40 ] || return 1 ;;
    *) return 1 ;;
  esac
  printf '%s\n' "$sha"
}

# pares únicos "dono/repo@tag" que ainda têm TODO(sha)
pairs=$(grep 'TODO(sha)' "$FILE" | sed -nE 's/.*uses:[[:space:]]+([^[:space:]@]+)@([^[:space:]]+).*/\1@\2/p' | sort -u)
[ -n "$pairs" ] || { echo "Nada a fixar em $FILE (sem TODO(sha))."; exit 0; }

tmp=$(mktemp)
cp "$FILE" "$tmp"
for pair in $pairs; do
  repo=${pair%@*}; tag=${pair#*@}
  sha=$(resolve "$repo" "$tag") || { echo "falha ao resolver $repo@$tag" >&2; rm -f "$tmp"; exit 1; }
  echo "$repo@$tag -> $sha"
  # escapa metacaracteres para o sed (barra, ponto)
  r=$(printf '%s' "$repo" | sed 's/[.[\*^$/]/\\&/g'); t=$(printf '%s' "$tag" | sed 's/[.[\*^$/]/\\&/g')
  sed -E -i "s|(uses:[[:space:]]+)$r@$t[[:space:]]+#[[:space:]]*TODO\(sha\).*|\1$repo@$sha # $tag|" "$tmp"
done

if [ "$MODE" = dry ]; then
  diff -u "$FILE" "$tmp" || true
  rm -f "$tmp"
else
  mv "$tmp" "$FILE"
  echo "Pronto: $FILE atualizado. Revise com git diff; o bloco de comentário no topo do arquivo já pode ser apagado."
fi
