package it.calolenoci.resource;

import it.calolenoci.service.RiordinoService;
import jakarta.json.Json;
import jakarta.ws.rs.ForbiddenException;
import org.eclipse.microprofile.jwt.JsonWebToken;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class RiordinoResourceTest {
    private final RiordinoResource resource = new RiordinoResource();

    @BeforeEach void setup() {
        resource.jwt = mock(JsonWebToken.class);
        resource.service = mock(RiordinoService.class);
        resource.user = "TEST";
    }

    @Test void adminSenzaPermessoNonAccedeAncheSeGestiscePrezzi() {
        when(resource.jwt.getGroups()).thenReturn(Set.of("Admin"));
        when(resource.jwt.getClaim("permissions")).thenReturn(Json.createArrayBuilder().add("prezzi_articoli.view").build());
        assertThrows(ForbiddenException.class, resource::fornitori);
        assertThrows(ForbiddenException.class, () -> resource.cerca(2351,"007008",3,false));
        assertThrows(ForbiddenException.class, () -> resource.crea(null));
        verifyNoInteractions(resource.service);
    }

    @Test void permessoAbilitaLetturaEScritturaIndipendentementeDalRuolo() {
        when(resource.jwt.getGroups()).thenReturn(Set.of("Venditore"));
        when(resource.jwt.getClaim("permissions")).thenReturn(Json.createArrayBuilder().add("riordino_magazzino.view").build());
        resource.fornitori();
        resource.cerca(2351,"007008",3,false);
        resource.crea(null);
        verify(resource.service).fornitori();
        verify(resource.service).cerca(2351,"007008",3,false);
        verify(resource.service).crea(null,"TEST");
    }
}
