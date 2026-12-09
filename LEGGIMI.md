# Oracle Data Pump Toolkit

Strumento per migrare schemi Oracle con Data Pump senza compilare nulla a mano.
Raccoglie i valori dai due database, li unisce in un `config.env` e genera gli script già pronti, numerati nell'ordine di esecuzione. Non modifica nulla da solo: gli script generati li lanci tu.

## Cosa c'è dentro

| File | Cosa fa |
| --- | --- |
| `raccogli_valori.sh` | Si lancia sul server di ogni database. Legge versione, charset, schemi, tablespace, storage (ASM/filesystem), CDB/PDB, TDE. Scrive `valori_src.env` / `valori_tgt.env` e un report. |
| `unisci_valori.sh` | Unisce i due file in `config.env` e avvisa su incompatibilità (charset, compatible, cifratura, ASM, LONG). |
| `genera_kit.sh` | Da `config.env` crea la cartella `kit_<dump>/` con gli script pronti e `brogliaccio.md`. |
| `modelli/Brogliaccio Data Pump.md` | Modello del brogliaccio: riferimento su cosa fa ogni comando e cosa fare se qualcosa va storto. Serve a `genera_kit.sh`, non spostarlo. |
| `lavoro/` | Cartella vuota dove lavorare: ci metti i `valori_*.env`, il `config.env` e il kit generato. |

## Uso, in 6 passi

1. **Sorgente**, come `oracle`:
   `export ORACLE_SID=<sid> ORACLE_HOME=<home>` poi `./raccogli_valori.sh src [SCHEMA1,SCHEMA2]`
   Senza schemi prende tutti quelli applicativi.
2. **Target**, come `oracle`: stessi export, poi `./raccogli_valori.sh tgt`
3. Porta i due `valori_*.env` in `lavoro/` e lancia:
   `../unisci_valori.sh valori_src.env valori_tgt.env > config.env`
4. Apri `config.env` e completa `SRC_TNS`, `TGT_TNS` e `TGT_HOST` (IP raggiungibile dal sorgente, non l'IP NAT di VirtualBox). In fondo ci sono le opzioni facoltative.
5. `../genera_kit.sh config.env` crea `kit_<dump>/`.
6. Esegui gli script del kit nell'ordine indicato in `00_LEGGIMI.md`, sorgente e target.

`raccogli_valori.sh` è l'unico file da copiare sui server dei database.

## Metodi

- `METODO="dump"` (default): export su file, copia sul target, import.
- `METODO="network"`: import diretto via db link, senza file. Non va usato se ci sono colonne LONG (`ORA-31679`).

## Rilevato in automatico

Charset e compatible diversi, parallelismo in base alle CPU, RAC (`cluster=n`), target su ASM o filesystem (con o senza OMF), CDB/PDB (si ferma nel `CDB$ROOT`), dati cifrati TDE (`ENCRYPTION=yes`), colonne LONG.

## Promemoria

- Per expdp/impdp con Easy Connect serve il prefisso `//` (`//host:1521/servizio`): il generatore lo aggiunge.
- Prima dell'import sul target servono i tablespace degli schemi e i tablespace di default degli utenti: li crea `35_tgt_tablespace.sql`.
- Sorgente RAC: l'export va lanciato sul nodo dove sta la directory.
- Le password non finiscono mai nei file: le chiedono expdp/impdp.
- Se il target ha uno standby non usare `DISABLE_ARCHIVE_LOGGING`.

## Limiti noti

- Gestisce la modalità per schemi. `tabelle`, `full` e transportable tablespaces non sono generati.
- Controlli profondi (`63`, `64`, `65`) e modalità `network` non ancora provati su un database reale.
- Solo Linux con bash.
