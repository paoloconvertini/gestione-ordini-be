package it.calolenoci.resource;

import it.calolenoci.dto.RiordinoMagazzinoDto;
import io.quarkus.security.Authenticated;
import it.calolenoci.service.RiordinoService;
import org.eclipse.microprofile.jwt.JsonWebToken;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.jwt.Claims;
import org.eclipse.microprofile.jwt.Claim;
import jakarta.enterprise.context.RequestScoped;
import java.util.List;

@Path("api/riordino")
@Authenticated
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@RequestScoped
public class RiordinoResource {
    @Inject JsonWebToken jwt;
    @Inject RiordinoService service;
    @Inject @Claim(standard = Claims.upn) String user;

    @GET
    @Path("fornitori")
    public List<RiordinoMagazzinoDto.Fornitore> fornitori() {
        verificaPermesso();
        return service.fornitori();
    }

    @GET
    public RiordinoMagazzinoDto cerca(@QueryParam("gruppo") int gruppo, @QueryParam("conto") String conto,
                                        @QueryParam("mesi") int mesi, @QueryParam("senzaScarichi") boolean senzaScarichi) {
        verificaPermesso();
        return service.cerca(gruppo, conto, mesi, senzaScarichi);
    }

    @POST
    public RiordinoMagazzinoDto.Ordine crea(RiordinoMagazzinoDto.Richiesta richiesta) {
        verificaPermesso();
        return service.crea(richiesta, user);
    }

    private void verificaPermesso() {
        PermessiJwt.verifica(jwt, "riordino_magazzino.view", "Non hai il permesso per gestire il riordino magazzino");
    }
}
