package it.calolenoci.service;

import it.calolenoci.dto.ArticoloDto;
import it.calolenoci.dto.RiordinoMagazzinoDto;
import it.calolenoci.dto.RiordinoMagazzinoDto.*;
import it.calolenoci.entity.OrdineFornitore;
import it.calolenoci.entity.OrdineFornitoreDettaglio;
import it.calolenoci.entity.PianoConti;
import it.calolenoci.entity.PianoContiId;
import it.calolenoci.exception.BusinessException;
import it.calolenoci.mapper.OafArticoloMapper;
import it.calolenoci.mapper.OrdineFornitoreMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

@ApplicationScoped
public class RiordinoService {
    @Inject EntityManager em;
    @Inject OrdineFornitoreMapper testate;
    @Inject OafArticoloMapper dettagli;

    // Per i soli codici numerici senza corrispondenza esatta accetta una sola anagrafica.
    private static final String CONTI = """
            WITH codici AS (
                SELECT DISTINCT GRUPPOF,CONTOF FROM FORNALTERNATIVI
            ), numerici AS (
                SELECT GRUPPOCONTO,TRY_CONVERT(int,SOTTOCONTO) numero,MIN(SOTTOCONTO) conto
                FROM PIANOCONTI WHERE RTRIM(SOTTOCONTO) NOT LIKE '%[^0-9]%' AND SOTTOCONTO<>''
                GROUP BY GRUPPOCONTO,TRY_CONVERT(int,SOTTOCONTO) HAVING COUNT(*)=1
            ), abbinamenti AS (
                SELECT f.GRUPPOF,f.CONTOF,COALESCE(p.SOTTOCONTO,n.conto) conto
                FROM codici f LEFT JOIN PIANOCONTI p
                  ON p.GRUPPOCONTO=f.GRUPPOF AND p.SOTTOCONTO=f.CONTOF
                LEFT JOIN numerici n ON n.GRUPPOCONTO=f.GRUPPOF AND f.CONTOF<>''
                  AND RTRIM(f.CONTOF) NOT LIKE '%[^0-9]%' AND TRY_CONVERT(int,f.CONTOF)=n.numero
            )
            """;

    public List<Fornitore> fornitori() {
        List<Object[]> rows = em.createNativeQuery(CONTI + """
                SELECT DISTINCT p.GRUPPOCONTO,p.SOTTOCONTO,p.INTESTAZIONE
                FROM abbinamenti f JOIN PIANOCONTI p ON p.GRUPPOCONTO=f.GRUPPOF AND p.SOTTOCONTO=f.conto
                ORDER BY p.INTESTAZIONE,p.GRUPPOCONTO,p.SOTTOCONTO
                """).getResultList();
        return rows.stream().map(r -> new Fornitore(numero(r[0]), testo(r[1]), testo(r[2]))).toList();
    }

    public RiordinoMagazzinoDto cerca(int gruppo, String conto, int mesi, boolean senzaScarichi) {
        return cerca(gruppo,conto,mesi,senzaScarichi,List.of());
    }

    private RiordinoMagazzinoDto cerca(int gruppo, String conto, int mesi, boolean senzaScarichi,
                                        List<String> articoli) {
        if (conto == null || conto.isBlank() || mesi < 3 || mesi > 12)
            throw new BusinessException("Selezionare un fornitore e un periodo da 3 a 12 mesi.");
        LocalDate al = LocalDate.now(ZoneId.of("Europe/Rome"));
        LocalDate dal = al.minusMonths(mesi);
        List<String> conti = em.createNativeQuery(CONTI + """
                SELECT CONTOF FROM abbinamenti WHERE GRUPPOF=:gruppo AND conto=:conto
                """).setParameter("gruppo",gruppo).setParameter("conto",conto).getResultList();
        if (conti.isEmpty()) return new RiordinoMagazzinoDto(dal,al,List.of());
        Map<String,List<Arrivo>> arrivi = arrivi(gruppo, conto);
        String filtro = articoli.isEmpty() ? "" : "AND fa.ARTICOLO IN (:articoli)";
        var query = em.createNativeQuery("""
                WITH forniti AS (
                    SELECT DISTINCT fa.ARTICOLO FROM FORNALTERNATIVI fa
                    WHERE fa.GRUPPOF=:gruppo AND fa.CONTOF IN (:conti) %s
                ), movimenti AS (
                    SELECT m.MARTICOLO,
                        SUM(CAST(m.MQUANTITA AS decimal(24,6))*t.CARICHI) carichi,
                        SUM(CAST(m.MQUANTITA AS decimal(24,6))*t.SCARICHI) scarichi
                    FROM MAGAZZINO m JOIN TMMC t ON t.MCAUSALE=m.MCAUSALE
                    JOIN forniti f ON f.ARTICOLO=m.MARTICOLO
                    WHERE m.DATAOPMAGAZZINO>=:dal AND m.DATAOPMAGAZZINO<:fine
                    GROUP BY m.MARTICOLO
                ), saldi AS (
                    SELECT s.MARTICOLO,SUM(CAST(s.QGIACENZA AS decimal(24,6))) giacenza
                    FROM SALDIMAGAZZINO s JOIN forniti f ON f.ARTICOLO=s.MARTICOLO
                    WHERE s.QTY='1' GROUP BY s.MARTICOLO
                )
                SELECT a.ARTICOLO,a.DESCRARTICOLO,a.UNITAMISURA,a.CODICEIVA,
                       m.carichi,m.scarichi,s.giacenza
                FROM forniti f JOIN ARTICOLI_TAB a ON a.ARTICOLO=f.ARTICOLO
                LEFT JOIN movimenti m ON m.MARTICOLO=a.ARTICOLO
                LEFT JOIN saldi s ON s.MARTICOLO=a.ARTICOLO
                %s
                ORDER BY a.DESCRARTICOLO,a.ARTICOLO
                """.formatted(filtro, senzaScarichi ? "" : "WHERE m.scarichi<>0")).setParameter("gruppo",gruppo).setParameter("conti",conti)
                .setParameter("dal",dal).setParameter("fine",al.plusDays(1));
        if (!articoli.isEmpty()) query.setParameter("articoli",articoli);
        List<Object[]> rows = query.getResultList();
        return new RiordinoMagazzinoDto(dal, al, rows.stream().map(r -> {
            String codice = testo(r[0]);
            List<Arrivo> ordini = arrivi.getOrDefault(codice,List.of());
            List<Arrivo> ordiniFinestra = ordini.stream().filter(o -> o.data() != null
                    && !o.data().isBefore(dal) && !o.data().isAfter(al)).toList();
            List<Arrivo> ordiniPrecedenti = ordini.stream().filter(o -> o.data() == null || o.data().isBefore(dal)).toList();
            BigDecimal attesi = ordiniFinestra.stream().map(Arrivo::residuo).reduce(BigDecimal.ZERO,BigDecimal::add);
            BigDecimal precedenti = ordiniPrecedenti.stream().map(Arrivo::residuo).reduce(BigDecimal.ZERO,BigDecimal::add);
            BigDecimal scarichi = quantita(r[5]);
            BigDecimal giacenza = quantita(r[6]);
            return new Articolo(codice,testo(r[1]),testo(r[2]),testo(r[3]),quantita(r[4]),scarichi,
                    giacenza,ordiniFinestra,ordiniPrecedenti,attesi,precedenti,
                    scarichi.subtract(giacenza).subtract(attesi).max(BigDecimal.ZERO));
        }).toList());
    }

    private Map<String,List<Arrivo>> arrivi(int gruppo, String conto) {
        // Alcune copie di sviluppo non contengono la vista Plurima.
        boolean vista = em.createNativeQuery("SELECT OBJECT_ID('dbo.VIEWOFEVASI')").getSingleResult() != null;
        String evasi = vista ? "LEFT JOIN dbo.VIEWOFEVASI e ON e.PID=d.PROGRGENERALE" : """
                OUTER APPLY (SELECT SUM(m.MQUANTITA) totEvaso FROM MAGAZZINO m
                    WHERE m.PROVENIENZA='O' AND m.PID=d.PROGRGENERALE) e
                """;
        List<Object[]> rows = em.createNativeQuery("""
                SELECT d.OARTICOLO,o.ANNOOAF,o.SERIEOAF,o.PROGRESSIVOOAF,CAST(o.DATAORDINE AS date),
                       SUM(CAST(d.OQUANTITA AS decimal(24,6))-CAST(COALESCE(e.totEvaso,0) AS decimal(24,6)))
                FROM ORDFOR o JOIN ORDFOR2 d ON d.ANNOOAF=o.ANNOOAF AND d.SERIEOAF=o.SERIEOAF
                    AND d.PROGRESSIVOOAF=o.PROGRESSIVOOAF
                %s
                WHERE o.GRUPPOFOAF=:gruppo AND o.CONTOFOAF=:conto AND d.TIPORIGOOAF=' '
                    AND COALESCE(d.OSALDOACCONTO,'')<>'S' AND d.OQUANTITA>COALESCE(e.totEvaso,0)
                GROUP BY d.OARTICOLO,o.ANNOOAF,o.SERIEOAF,o.PROGRESSIVOOAF,o.DATAORDINE
                ORDER BY o.DATAORDINE,o.PROGRESSIVOOAF
                """.formatted(evasi)).setParameter("gruppo",gruppo).setParameter("conto",conto).getResultList();
        Map<String,List<Arrivo>> result = new HashMap<>();
        for (Object[] r : rows) {
            LocalDate data = r[4] == null ? null : LocalDate.parse(r[4].toString());
            result.computeIfAbsent(testo(r[0]), k -> new ArrayList<>())
                    .add(new Arrivo(numero(r[1]),testo(r[2]),numero(r[3]),data,quantita(r[5])));
        }
        return result;
    }

    private static String testo(Object value) { return Objects.toString(value,"").stripTrailing(); }
    private static int numero(Object value) { return ((Number)value).intValue(); }
    private static BigDecimal quantita(Object value) {
        return value == null ? BigDecimal.ZERO : new BigDecimal(value.toString()).setScale(3,java.math.RoundingMode.HALF_UP);
    }

    @Transactional
    public Ordine crea(Richiesta richiesta, String user) {
        if (richiesta == null || richiesta.righe() == null || richiesta.righe().isEmpty()
                || richiesta.conto() == null || user == null || user.isBlank())
            throw new BusinessException("Fornitore, operatore e righe sono obbligatori.");
        PianoConti p = PianoConti.findById(new PianoContiId(richiesta.gruppo(),richiesta.conto()));
        if (p == null) throw new BusinessException("Fornitore non trovato.");
        int anno = LocalDate.now().getYear();
        int progressivo = numero(em.createNativeQuery("""
                SELECT COALESCE(MAX(PROGRESSIVOOAF),0)+1 FROM ORDFOR WITH (UPDLOCK,HOLDLOCK)
                WHERE ANNOOAF=:anno
                """).setParameter("anno",anno).getSingleResult());
        Map<String,Articolo> disponibili = new HashMap<>();
        List<String> codici = richiesta.righe().stream().map(r -> {
            if (r == null || r.codice() == null || r.codice().isBlank())
                throw new BusinessException("Codice articolo mancante.");
            return r.codice();
        }).toList();
        // SQL Server limita i parametri per istruzione.
        for (int i=0; i<codici.size(); i+=1000) {
            cerca(richiesta.gruppo(),richiesta.conto(),richiesta.mesi(),true,
                    codici.subList(i,Math.min(i+1000,codici.size()))).articoli()
                    .forEach(a -> disponibili.put(a.codice(),a));
        }
        ArticoloDto dati = new ArticoloDto();
        dati.setGruppoConto(p.getGruppoConto());
        dati.setSottoConto(p.getSottoConto());
        dati.setBanca(p.getBanca());
        dati.setCodPagamento(p.getCodPagamento());
        OrdineFornitore ordine = testate.buildOAF(dati,progressivo,"B",user);
        int id = numero(em.createNativeQuery("""
                SELECT COALESCE(MAX(PROGRGENERALE),0) FROM ORDFOR2 WITH (UPDLOCK,HOLDLOCK)
                """).getSingleResult());
        List<OrdineFornitoreDettaglio> righe = new ArrayList<>();
        for (Riga r : richiesta.righe()) {
            if (r.quantita() == null || r.quantita().signum() <= 0
                    || r.quantita().stripTrailingZeros().scale() > 3 || !Double.isFinite(r.quantita().doubleValue()))
                throw new BusinessException("Inserire quantità positive con massimo tre decimali.");
            Articolo a = disponibili.remove(r.codice());
            if (a == null) throw new BusinessException("Articolo duplicato o non associato al fornitore.");
            if (!uguali(a.inArrivo(),r.inArrivo()) || !uguali(a.giacenza(),r.giacenza()) || !uguali(a.scarichi(),r.scarichi()))
                throw new BusinessException("Dati cambiati per " + a.codice() + ". Ripetere la ricerca.");
            OrdineFornitoreDettaglio d = new OrdineFornitoreDettaglio();
            dettagli.settaCampi(user,d);
            d.setAnno(ordine.getAnno());
            d.setSerie(ordine.getSerie());
            d.setProgressivo(progressivo);
            d.setProgrGenerale(++id);
            d.setRigo(righe.size()+1);
            d.setTipoRigo(" ");
            d.setPid(0);
            d.setProvenienza(" ");
            d.setMagazzino(ordine.getMagazzino());
            d.setOArticolo(a.codice());
            d.setODescrArticolo(a.descrizione());
            d.setOUnitaMisura(a.unita());
            d.setOCodiceIva(a.iva());
            d.setOQuantita(r.quantita().doubleValue());
            d.setOQuantitaV(d.getOQuantita());
            d.setOquantita2(0D);
            d.setOColli(0);
            d.setCampoUser5(" ");
            d.setNota(" ");
            righe.add(d);
        }
        ordine.persist();
        OrdineFornitoreDettaglio.persist(righe);
        em.flush();
        return new Ordine(ordine.getAnno(),ordine.getSerie(),progressivo);
    }

    private static boolean uguali(BigDecimal valore, BigDecimal ricevuto) {
        return ricevuto != null && valore.compareTo(ricevuto) == 0;
    }
}
