package it.calolenoci.service;

import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;
import it.calolenoci.dto.RiordinoMagazzinoDto.*;
import it.calolenoci.exception.BusinessException;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class RiordinoServiceTest {
    @Inject EntityManager em;
    @Inject RiordinoService service;

    @Test void periodoObbligatorio() {
        assertThrows(BusinessException.class, () -> service.cerca(2351,"000001",2,false));
        assertThrows(BusinessException.class, () -> service.cerca(2351,"000001",13,false));
    }

    @Test @TestTransaction void ordineAutonomoConCaricoParzialeETuttiIMagazzini() {
        String codice = "T" + UUID.randomUUID().toString().replace("-","").substring(0,12);
        String conto = codice.substring(0,6);
        em.createNativeQuery("INSERT INTO PIANOCONTI(GRUPPOCONTO,SOTTOCONTO,INTESTAZIONE) VALUES(2351,:c,'TEST RIORDINO')")
                .setParameter("c",conto).executeUpdate();
        em.createNativeQuery("INSERT INTO ARTICOLI_TAB(ARTICOLO,DESCRARTICOLO,UNITAMISURA,CODICEIVA) VALUES(:a,'Test','PZ','22')")
                .setParameter("a",codice).executeUpdate();
        em.createNativeQuery("INSERT INTO FORNALTERNATIVI(ARTICOLO,GRUPPOF,CONTOF) VALUES(:a,2351,:c)")
                .setParameter("a",codice).setParameter("c",conto).executeUpdate();
        assertTrue(service.fornitori().stream().anyMatch(f -> conto.equals(f.conto())));
        em.createNativeQuery("""
                INSERT INTO SALDIMAGAZZINO(MARTICOLO,VAR1,VAR2,VAR3,VAR4,VAR5,MMAGAZZINO,QTY,QGIACENZA)
                VALUES(:a,'','','','','','B','1',80),(:a,'','','','','','C','1',1)
                """).setParameter("a",codice).executeUpdate();
        assertTrue(service.cerca(2351,conto,3,false).articoli().isEmpty());
        assertEquals(1,service.cerca(2351,conto,3,true).articoli().size());
        movimento(codice,"S01",277,0,0);
        movimento(codice,"S01",10,-5,0);
        movimento(codice,"C01",170,0,0);
        Articolo a = service.cerca(2351,conto,3,false).articoli().get(0);
        assertEquals(196,a.proposta().intValueExact());
        Ordine o = service.crea(new Richiesta(2351,conto,3,List.of(new Riga(codice,BigDecimal.valueOf(60),
                a.inArrivo(),a.giacenza(),a.scarichi()))),"TEST");
        assertEquals("B",o.serie());
        int id = ((Number)em.createNativeQuery("SELECT PROGRGENERALE FROM ORDFOR2 WHERE OARTICOLO=:a AND PID=0")
                .setParameter("a",codice).getSingleResult()).intValue();
        movimento(codice,"C01",10,0,id);
        var situazione = service.cerca(2351,conto,3,false);
        Articolo b = situazione.articoli().get(0);
        assertEquals(180,b.carichi().intValueExact());
        assertEquals(50,b.inArrivo().intValueExact());
        assertEquals(146,b.proposta().intValueExact());
        assertEquals(o.progressivo(),b.ordini().get(0).progressivo());
        em.createNativeQuery("""
                UPDATE ORDFOR SET DATAORDINE=:data
                WHERE ANNOOAF=:anno AND SERIEOAF=:serie AND PROGRESSIVOOAF=:progressivo
                """).setParameter("data",situazione.dal().minusDays(1)).setParameter("anno",o.anno())
                .setParameter("serie",o.serie()).setParameter("progressivo",o.progressivo()).executeUpdate();
        Articolo precedente = service.cerca(2351,conto,3,false).articoli().get(0);
        assertTrue(precedente.ordini().isEmpty());
        assertEquals(0,precedente.inArrivo().intValueExact());
        assertEquals(50,precedente.inArrivoPrecedenti().intValueExact());
        assertEquals(o.progressivo(),precedente.ordiniPrecedenti().get(0).progressivo());
        assertEquals(196,precedente.proposta().intValueExact());
        em.createNativeQuery("UPDATE ORDFOR2 SET OSALDOACCONTO='S' WHERE PROGRGENERALE=:id")
                .setParameter("id",id).executeUpdate();
        assertTrue(service.cerca(2351,conto,3,false).articoli().get(0).ordini().isEmpty());
        var superata = new Riga(codice,BigDecimal.ONE,b.inArrivo(),b.giacenza(),b.scarichi());
        assertThrows(BusinessException.class, () -> service.crea(
                new Richiesta(2351,conto,3,List.of(superata)),"TEST"));
    }

    @Test @TestTransaction void contoNumericoSenzaZeriSoloSeUnivoco() {
        int gruppo = 8000 + Math.floorMod(UUID.randomUUID().hashCode(),1900);
        String codice = "T" + UUID.randomUUID().toString().replace("-","").substring(0,12);
        em.createNativeQuery("INSERT INTO PIANOCONTI(GRUPPOCONTO,SOTTOCONTO,INTESTAZIONE) VALUES(:g,'007008','TEST')")
                .setParameter("g",gruppo).executeUpdate();
        em.createNativeQuery("INSERT INTO ARTICOLI_TAB(ARTICOLO,DESCRARTICOLO) VALUES(:a,'Test')")
                .setParameter("a",codice).executeUpdate();
        em.createNativeQuery("INSERT INTO FORNALTERNATIVI(ARTICOLO,GRUPPOF,CONTOF) VALUES(:a,:g,'7008')")
                .setParameter("g",gruppo).setParameter("a",codice).executeUpdate();
        assertEquals(1,service.cerca(gruppo,"007008",12,true).articoli().size());
        em.createNativeQuery("INSERT INTO PIANOCONTI(GRUPPOCONTO,SOTTOCONTO,INTESTAZIONE) VALUES(:g,'07008','TEST')")
                .setParameter("g",gruppo).executeUpdate();
        assertTrue(service.cerca(gruppo,"007008",12,true).articoli().isEmpty());
    }

    @Test @TestTransaction void rifiutaOrdineMistoSenzaSalvareNeancheLaRigaValida() {
        String primo = "A" + UUID.randomUUID().toString().replace("-","").substring(0,12);
        String secondo = "B" + primo.substring(1);
        for (String codice : List.of(primo,secondo)) {
            String conto = codice.substring(0,6);
            em.createNativeQuery("INSERT INTO PIANOCONTI(GRUPPOCONTO,SOTTOCONTO,INTESTAZIONE) VALUES(2351,:c,'TEST')")
                    .setParameter("c",conto).executeUpdate();
            em.createNativeQuery("INSERT INTO ARTICOLI_TAB(ARTICOLO,DESCRARTICOLO) VALUES(:a,'Test')")
                    .setParameter("a",codice).executeUpdate();
            em.createNativeQuery("INSERT INTO FORNALTERNATIVI(ARTICOLO,GRUPPOF,CONTOF) VALUES(:a,2351,:c)")
                    .setParameter("a",codice).setParameter("c",conto).executeUpdate();
        }
        var righe = List.of(primo,secondo).stream().map(codice ->
                new Riga(codice,BigDecimal.ONE,BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO)).toList();
        String conto = primo.substring(0,6);
        var errore = assertThrows(BusinessException.class, () ->
                service.crea(new Richiesta(2351,conto,3,righe),"TEST"));
        assertTrue(errore.getMessage().contains("non associato"));
        assertEquals(0,((Number)em.createNativeQuery("SELECT COUNT(*) FROM ORDFOR WHERE GRUPPOFOAF=2351 AND CONTOFOAF=:c")
                .setParameter("c",conto).getSingleResult()).intValue());
    }

    private void movimento(String codice,String causale,int quantita,int mesi,int pid) {
        int id = -Math.floorMod(UUID.randomUUID().hashCode(),999999999)-1;
        em.createNativeQuery("""
                INSERT INTO MAGAZZINO(ANNO,SERIEMAGAZZINO,PROGRESSIVOMAG,FLAGCONTROMAG,RIGO,
                    PROGRGENERALE,MARTICOLO,MQUANTITA,MCAUSALE,DATAOPMAGAZZINO,PROVENIENZA,PID)
                VALUES(2026,'TST',:id,' ',1,:id,:a,:q,:c,DATEADD(month,:mesi,GETDATE()),'O',:pid)
                """).setParameter("id",id).setParameter("a",codice).setParameter("q",quantita)
                .setParameter("c",causale).setParameter("mesi",mesi).setParameter("pid",pid).executeUpdate();
    }
}
