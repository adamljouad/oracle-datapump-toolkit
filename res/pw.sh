#!/bin/bash
# Generato da Oracle Data Pump Toolkit. Uso: _pw.sh <wrapper> <passo>
# Esegue un passo con la password gia' nota, senza prompt: la password arriva dalla variabile DPKIT_PW oppure dalla
# prima riga dello stdin. expdp/impdp vengono sostituiti (solo per questo passo) da uno shim che mette "userid" in un
# file di parametri con permessi 600, cancellato appena il programma si e' collegato. La password non compare mai
# tra gli argomenti dei processi (ps) ne' nei log.
cd "$(dirname "$0")" || exit 1
W="$1"; S="$2"
if [ -z "${DPKIT_PW:-}" ]; then IFS= read -r DPKIT_PW; fi
export DPKIT_PW
SHIM="$(mktemp -d /tmp/dpkit.shim.XXXXXXXX)" || exit 1
chmod 700 "$SHIM"
for t in expdp impdp; do
cat > "$SHIM/$t" <<'EOS'
#!/bin/bash
t="$(basename "$0")"
conn="$1"; shift
real="${ORACLE_HOME:?ORACLE_HOME non impostato}/bin/$t"
[ -x "$real" ] || { echo "Non trovo $real"; exit 1; }
pw="$DPKIT_PW"
case "$pw" in *[!A-Za-z0-9_#]*) pw="\"$pw\"" ;; esac
user="${conn%%@*}"
if [ "$user" = "$conn" ]; then cred="$user/$pw"; else cred="$user/$pw@${conn#*@}"; fi
pf="$(mktemp /tmp/dpkit.pf.XXXXXXXX)"; chmod 600 "$pf"
printf 'userid=%s\n' "$cred" > "$pf"
args=()
for a in "$@"; do
  case "$a" in parfile=*) [ -f "${a#parfile=}" ] && cat "${a#parfile=}" >> "$pf" ;; *) args+=("$a") ;; esac
done
( sleep 30; rm -f "$pf" ) >/dev/null 2>&1 &
"$real" "parfile=$pf" "${args[@]}"; rc=$?
rm -f "$pf"
exit $rc
EOS
chmod 700 "$SHIM/$t"
done
export DPKIT_SHIM="$SHIM"
bash "$W" "$S"; rc=$?
rm -rf "$SHIM"
exit $rc
