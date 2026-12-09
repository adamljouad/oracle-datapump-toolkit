#!/bin/bash
# Confronta struttura e hash dei dati. Servono nella stessa cartella:
#   struttura_src.txt struttura_tgt.txt hash_src.txt hash_tgt.txt
# Con REMAP_SCHEMA i nomi degli schemi differiscono e il confronto va letto a mano.
export LC_ALL=C
TMP=$(mktemp -d)
tot=0
for t in struttura hash; do
  if [ ! -r "${t}_src.txt" ] || [ ! -r "${t}_tgt.txt" ]; then echo "Mancano ${t}_src.txt / ${t}_tgt.txt"; tot=1; continue; fi
  grep -v '^[[:space:]]*$' "${t}_src.txt" | sort > "$TMP/${t}_s"
  grep -v '^[[:space:]]*$' "${t}_tgt.txt" | sort > "$TMP/${t}_t"
  echo "=== $t: $(wc -l < "$TMP/${t}_s") righe sorgente, $(wc -l < "$TMP/${t}_t") righe target"
  if diff "$TMP/${t}_s" "$TMP/${t}_t" > "$TMP/${t}_d"; then
    echo "IDENTICO"
  else
    tot=1
    echo "DIFFERENZE per categoria (< solo sorgente, > solo target):"
    grep -E '^[<>]' "$TMP/${t}_d" | sed 's/^\(.\) /\1 /' | awk -F';' '{print substr($1,1,1) " " substr($1,3)}' | sort | uniq -c
    echo "--- dettaglio (prime 40 righe):"
    grep -E '^[<>]' "$TMP/${t}_d" | head -40
  fi
done
rm -rf "$TMP"
exit $tot
