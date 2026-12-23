package it.calolenoci.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record RiordinoMagazzinoDto(LocalDate dal, LocalDate al, List<Articolo> articoli) {
    public record Fornitore(int gruppo, String conto, String nome) {}
    public record Arrivo(int anno, String serie, int progressivo, LocalDate data, BigDecimal residuo) {}
    public record Articolo(String codice, String descrizione, String unita, String iva,
                           BigDecimal carichi, BigDecimal scarichi, BigDecimal giacenza,
                           List<Arrivo> ordini, List<Arrivo> ordiniPrecedenti,
                           BigDecimal inArrivo, BigDecimal inArrivoPrecedenti, BigDecimal proposta) {}
    public record Riga(String codice, BigDecimal quantita, BigDecimal inArrivo,
                       BigDecimal giacenza, BigDecimal scarichi) {}
    public record Richiesta(int gruppo, String conto, int mesi, List<Riga> righe) {}
    public record Ordine(int anno, String serie, int progressivo) {}
}
