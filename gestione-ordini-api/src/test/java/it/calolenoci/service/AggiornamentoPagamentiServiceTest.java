package it.calolenoci.service;

import org.eclipse.microprofile.context.ManagedExecutor;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;

import static it.calolenoci.service.AggiornamentoPagamentiService.Stato.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AggiornamentoPagamentiServiceTest {
    @Test
    void accodaUnaSolaRiconciliazioneERendeDisponibileLEsito() {
        var servizio = new AggiornamentoPagamentiService();
        servizio.executor = mock(ManagedExecutor.class);
        servizio.pagamenti = mock(ModalitaPagamentoService.class);
        var esito = new CompletableFuture<Void>();
        var nuovoEsito = new CompletableFuture<Void>();
        when(servizio.executor.runAsync(any(Runnable.class))).thenReturn(esito, nuovoEsito);

        assertEquals(IN_ATTESA, servizio.stato());
        assertEquals(IN_CORSO, servizio.avvia());
        assertEquals(IN_CORSO, servizio.avvia());
        verify(servizio.executor).runAsync(any(Runnable.class));
        verifyNoInteractions(servizio.pagamenti);

        esito.complete(null);
        assertEquals(COMPLETATO, servizio.stato());
        assertEquals(IN_CORSO, servizio.avvia());
        nuovoEsito.completeExceptionally(new IllegalStateException("Riconciliazione non riuscita"));
        assertEquals(FALLITO, servizio.stato());
    }
}
