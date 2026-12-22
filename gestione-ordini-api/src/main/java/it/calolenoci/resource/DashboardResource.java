package it.calolenoci.resource;

import io.quarkus.security.Authenticated;
import it.calolenoci.dto.DashboardDto;
import it.calolenoci.entity.GoPagamentoOrdine;
import it.calolenoci.enums.Ruolo;
import jakarta.annotation.security.RolesAllowed;
import jakarta.persistence.EntityManager;
import it.calolenoci.dto.FiltroOrdini;
import it.calolenoci.service.OrdineService;
import it.calolenoci.service.AggiornamentoPagamentiService;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.json.JsonArray;
import jakarta.json.JsonString;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.ForbiddenException;
import it.calolenoci.dto.OrdineNotaDaOrdinareDto;
import java.util.List;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.jwt.JsonWebToken;

import java.text.ParseException;

@Path("api/dashboard")
@Produces(MediaType.APPLICATION_JSON)
@Authenticated
@RequestScoped
public class DashboardResource {
    // Lo stato logistico può cambiare fra due riconciliazioni dei pagamenti.
    private static final String ORDINI_PAGAMENTI = """
             FROM GoPagamentoOrdine p LEFT JOIN GoOrdine g
               ON g.anno=p.anno AND g.serie=p.serie AND g.progressivo=p.progressivo
             WHERE (g.status IS NULL OR g.status <> 'ARCHIVIATO')
            """;
    private static final String STATO_PAGAMENTO = """
            CASE WHEN p.articolo='*SALDO' AND p.stato IN ('AL_PRONTO','PROGRAMMATO','DA_FATTURARE')
                 THEN CASE WHEN g.status='COMPLETO' THEN 'DA_FATTURARE' ELSE 'AL_PRONTO' END
                 ELSE p.stato END
            """;

    @Inject
    OrdineService service;

    @Inject
    JsonWebToken jwt;
    @Inject EntityManager em;
    @Inject AggiornamentoPagamentiService aggiornamentoPagamenti;


    @GET
    public DashboardDto get() throws ParseException {
        DashboardDto dto = new DashboardDto();
        if (jwt.getGroups().contains(Ruolo.ADMIN)) {
            dto.setFattureDaEmettere(contaOrdiniPagamento("DA_FATTURARE"));
            dto.setAnomaliePagamento(contaOrdiniPagamento("ANOMALIA"));
            dto.setControlloPagamenti(em.createQuery(
                    "SELECT MAX(p.controllatoIl) FROM GoPagamentoOrdine p", java.time.LocalDateTime.class).getSingleResult());
        }
        if (hasPerm("ordini_clienti.view")) {
            dto.setOrdiniAttivi(service.countDashboard(new FiltroOrdini()));
            FiltroOrdini daOrdinare = new FiltroOrdini();
            daOrdinare.setFiltroStatus("DA_ORDINARE");
            dto.setDaOrdinare(service.countDashboard(daOrdinare));
            FiltroOrdini modificati = new FiltroOrdini();
            modificati.setDaOrdinareModificati(true);
            modificati.setFiltroStatus("DA_ORDINARE");
            dto.setDaOrdinareModificati(service.countDashboard(modificati));
            dto.setDaOrdinareConNote(service.countOrdiniDaOrdinareConNote());
            FiltroOrdini carichi = new FiltroOrdini();
            carichi.setCarichiDaProcessare(true);
            dto.setCarichiDaProcessare(service.countDashboard(carichi));
            dto.setCarichiPiuVecchi(service.carichiPiuVecchi(carichi));
            FiltroOrdini senzaBolla = new FiltroOrdini();
            senzaBolla.setSenzaBolla(true);
            dto.setSenzaBolla(service.countDashboard(senzaBolla));
            if (hasPerm("ordini_clienti.warn_non_firmato")) {
                FiltroOrdini senzaFirma = new FiltroOrdini();
                senzaFirma.setFiltroStatus("ARCHIVIATO");
                senzaFirma.setSenzaFirma(true);
                dto.setArchiviatiSenzaFirma(service.countDashboard(senzaFirma));
            }
            if (hasPerm("articoli.codifica_articoli")) {
                FiltroOrdini filtro = new FiltroOrdini();
                filtro.setDaCodificare(true);
                dto.setDaCodificare(service.countDashboard(filtro));
            }
            if (hasPerm("logistica.update_veicolo")) {
                FiltroOrdini filtro = new FiltroOrdini();
                filtro.setConsegneDaProgrammare(true);
                dto.setConsegneDaProgrammare(service.countDashboard(filtro));
            }
            if (hasPerm("ordini_clienti.pronto_consegna")) {
                FiltroOrdini filtro = new FiltroOrdini();
                filtro.setProntoConsegna(true);
                dto.setProntoConsegna(service.countDashboard(filtro));
            }
        }
        return dto;
    }

    @GET
    @Path("/note-da-ordinare")
    public List<OrdineNotaDaOrdinareDto> noteDaOrdinare(@QueryParam("venditore") String venditore) throws ParseException {
        if (!hasPerm("ordini_clienti.view")) throw new ForbiddenException();
        return service.noteArticoliDaOrdinare(venditore);
    }

    @GET
    @Path("/articoli/{tipo}")
    public it.calolenoci.dto.DashboardArticoliDto articoli(@jakarta.ws.rs.PathParam("tipo") String tipo,
            @QueryParam("venditore") String venditore, @QueryParam("pagina") int pagina) throws ParseException {
        if (!hasPerm("ordini_clienti.view")) throw new ForbiddenException();
        String permission = switch (tipo) {
            case "codifica" -> "articoli.codifica_articoli";
            case "pronto" -> "ordini_clienti.pronto_consegna";
            case "programmare" -> "logistica.update_veicolo";
            case "firme" -> "ordini_clienti.warn_non_firmato";
            default -> "ordini_clienti.view";
        };
        if (!hasPerm(permission)) throw new ForbiddenException();
        if (pagina < 0 || pagina > 100000) throw new jakarta.ws.rs.BadRequestException();
        return service.articoliDashboard(tipo, venditore, pagina);
    }

    @GET
    @Path("/pagamenti")
    @RolesAllowed(Ruolo.ADMIN)
    public List<GoPagamentoOrdine> pagamenti() {
        return em.createQuery("SELECT p,g.status," + STATO_PAGAMENTO + ORDINI_PAGAMENTI
                + " ORDER BY p.anno,p.serie,p.progressivo,p.rigo", Object[].class).getResultList().stream()
                .map(row -> {
                    GoPagamentoOrdine p = (GoPagamentoOrdine)row[0];
                    em.detach(p);
                    p.setStatoOrdine((String)row[1]);
                    p.setStato((String)row[2]);
                    if ("*SALDO".equals(p.getArticolo())) p.setDataScadenza(null);
                    return p;
                }).toList();
    }

    public record StatoAggiornamento(AggiornamentoPagamentiService.Stato stato) {}

    @GET
    @Path("/pagamenti/aggiornamento")
    @RolesAllowed(Ruolo.ADMIN)
    public StatoAggiornamento statoAggiornamentoPagamenti() {
        return new StatoAggiornamento(aggiornamentoPagamenti.stato());
    }

    @POST
    @Path("/pagamenti/aggiornamento")
    @RolesAllowed(Ruolo.ADMIN)
    public Response avviaAggiornamentoPagamenti() {
        var stato = aggiornamentoPagamenti.avvia();
        var esito = new StatoAggiornamento(stato);
        return stato == AggiornamentoPagamentiService.Stato.FALLITO
                ? Response.status(Response.Status.SERVICE_UNAVAILABLE).entity(esito).build()
                : Response.accepted(esito).build();
    }

    private long contaOrdiniPagamento(String stato) {
        return em.createQuery("SELECT COUNT(*) FROM (SELECT DISTINCT p.anno AS anno,p.serie AS serie,p.progressivo AS progressivo"
                + ORDINI_PAGAMENTI + " AND " + STATO_PAGAMENTO + " = :stato) ordini", Long.class)
                .setParameter("stato",stato).getSingleResult();
    }

    private boolean hasPerm(String permission) {
        Object permissions = jwt.getClaim("permissions");
        return permissions instanceof JsonArray array && array.stream()
                .filter(JsonString.class::isInstance).map(JsonString.class::cast)
                .anyMatch(value -> permission.equals(value.getString()));
    }
}
