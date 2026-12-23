# Riordino magazzino

Pagina Angular /riordino-magazzino e API /api/riordino richiedono il permesso
`riordino_magazzino.view`. Applicare scripts/permesso_riordino_magazzino.sql
su MySQL auth e ripetere il login. Assegnazione iniziale solo ad Admin.
Il permesso prezzi rimane indipendente. Dopo la ricerca il fornitore e il
periodo sono bloccati. Nuova ricerca azzera anche le righe nascoste.
Il fornitore di acquisto viene da FORNALTERNATIVI, identificato da gruppo
e conto di PIANOCONTI. Il codice esatto ha precedenza. Per codici di sole
cifre, in assenza di corrispondenza esatta si accetta il conto numericamente
equivalente solo se univoco nello stesso gruppo.

## Calcolo

- Da oggi meno N mesi a oggi inclusi (Europe/Rome), con N da 3 a 12.
  MAGAZZINO.DATAOPMAGAZZINO delimita il periodo. Si somma MQUANTITA
  moltiplicata rispettivamente per TMMC.CARICHI e TMMC.SCARICHI. I resi
  con coefficiente negativo riducono la relativa quantità.
- La giacenza corrente somma SALDIMAGAZZINO.QGIACENZA con QTY='1' su
  tutti i magazzini, incluse quantità negative. Non si applica il filtro
  delle giacenze positive della gestione prezzi.
- Gli ordini aperti con DATAORDINE nel periodo di ricerca sono mostrati in
  In arrivo e sottratti dalla proposta. Gli ordini precedenti sono mostrati
  separatamente come Ordini in arrivo precedenti, con dettaglio e warning,
  e non entrano nel calcolo. Sono escluse le righe chiuse
  OSALDOACCONTO='S'. Si utilizza VIEWOFEVASI.totEvaso per PID. Se manca
  la vista si sommano i carichi MAGAZZINO con PROVENIENZA='O' e
  PID=ORDFOR2.PROGRGENERALE. Vedi estratti Plurima sql_inizi.txt
  1783357, 1783436 e 1809510. I flag nulli sono trattati come aperti.
- La proposta è max(0, scarichi − giacenza − in arrivo nel periodo). Solo i valori
  positivi sono preselezionati. Una quantità modificata può avere fino
  a tre decimali. Zero deseleziona la riga. I filtri escludono le righe
  nascoste dal riepilogo, la paginazione conserva le selezioni.

## Creazione e collaudo

Prima del salvataggio RiordinoService.crea verifica di nuovo l'associazione
al fornitore e confronta scarichi, giacenza e arrivi. La testata e le righe
sono create in una transazione. La numerazione usa i massimi di ORDFOR
per anno e ORDFOR2 per progressivo generale con UPDLOCK e HOLDLOCK.
Si riusano OrdineFornitoreMapper.buildOAF e OafArticoloMapper.settaCampi.
Serie B, magazzino di destinazione B, PID zero e provenienza vuota.
Il codice IVA è quello dell'articolo. Prezzi a zero da completare in Plurima.
Nessun invio al fornitore né aggiornamento degli ordini clienti.

RiordinoServiceTest verifica su SQL Server con rollback il caso 277 − 81 − 50
= 146, carico parziale, chiusura e modifica dei dati. I test Angular usano
un servizio simulato. Il DB locale non contiene VIEWOFEVASI. Prima del
rilascio confrontare con Mag00s8 gli stessi articoli e le stesse date su
dati rappresentativi, inclusi resi e trasferimenti, verificare gli arrivi
nella vista e l'apertura/modifica dell'ordine in Plurima. L'estrazione SQL
disponibile non documenta la query esatta del report.
