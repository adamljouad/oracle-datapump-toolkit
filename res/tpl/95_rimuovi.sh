#!/bin/bash
# __RM_LABEL__, come oracle. Pulizia finale del lavoro: file del job (dump, DDL con hash delle password, log),
# cartella del dump (solo se l'ha creata il toolkit e non contiene altro) e directory object.
# Non cancella mai una cartella con dentro file che non sono di questo job. Chiede conferma a ogni passo.
set -u
D="__RM_PATH__"
OBJ="__RM_DIR__"
case "$D" in
  ""|/|/u01|/u01/app|/home|/tmp|/var|/usr|/etc|/opt|"$HOME") echo "Il percorso $D e' troppo generico: non lo tocco."; exit 1 ;;
esac
[ -d "$D" ] || { echo "La cartella $D non esiste: niente da pulire."; D=""; }

if [ -n "$D" ]; then
  cd "$D" || exit 1
  MARK=no; [ -f .dpkit_creata ] && MARK=si
  FILES=$(ls -d __DUMP___[0-9]*.dmp extra___DUMP__.dmp extra___DUMP__.sql ddl___DUMP___*.sql exp___DUMP__.log exp_extra___DUMP__.log imp___DUMP__.log imp_extra___DUMP__.log imp_extra_sql___DUMP__.log 2>/dev/null)
  echo "Cartella: $D  (creata dal toolkit: $MARK)"
  if [ -n "$FILES" ]; then
    echo "File di questo job:"; ls -l $FILES; du -ch $FILES | tail -1
    echo "Attenzione: i DDL contengono gli hash delle password, i dump contengono i dati."
    read -r -p "Cancello questi file? (irreversibile) [s/N] " r
    if [ "$r" = "s" ]; then rm -f $FILES && echo "File cancellati."; else echo "File lasciati."; fi
  else
    echo "Nessun file di questo job in $D."
  fi
  rm -f /tmp/md5_dump.txt
  ALTRI=$(ls -A | grep -v '^\.dpkit_creata$')
  if [ -n "$ALTRI" ]; then
    echo "La cartella contiene altri file: non la rimuovo."
    echo "$ALTRI" | head -20
  elif [ "$MARK" = "si" ]; then
    read -r -p "Rimuovo la cartella $D (creata dal toolkit, ora vuota)? [s/N] " r
    if [ "$r" = "s" ]; then
      cd / && rm -f "$D/.dpkit_creata" && rmdir "$D" && echo "Cartella rimossa."
    else
      echo "Cartella lasciata."
    fi
  else
    echo "La cartella esisteva gia' prima del job: la lascio (e' vuota)."
  fi
fi

echo
read -r -p "Elimino anche il directory object $OBJ dal database? [s/N] " r
if [ "$r" = "s" ]; then
sqlplus -s / as sysdba <<SQL
set feedback on
drop directory $OBJ;
SQL
else
  echo "Directory object lasciato."
fi
__RM_EXTRA__
exit 0
