package it.calolenoci.service;

import io.quarkus.logging.Log;
import io.smallrye.context.api.ManagedExecutorConfig;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.context.ManagedExecutor;
import org.eclipse.microprofile.context.ThreadContext;

@ApplicationScoped
public class AggiornamentoPagamentiService {
    public enum Stato { IN_ATTESA, IN_CORSO, COMPLETATO, FALLITO }

    @Inject
    @ManagedExecutorConfig(propagated = {}, cleared = ThreadContext.ALL_REMAINING)
    ManagedExecutor executor;

    @Inject
    ModalitaPagamentoService pagamenti;

    private volatile Stato stato = Stato.IN_ATTESA;

    public Stato stato() {
        return stato;
    }

    public synchronized Stato avvia() {
        if (stato == Stato.IN_CORSO) {
            return Stato.IN_CORSO;
        }
        stato = Stato.IN_CORSO;
        try {
            executor.runAsync(pagamenti::riconcilia).whenComplete((risultato, errore) -> {
                if (errore == null) {
                    stato = Stato.COMPLETATO;
                } else {
                    fallito(errore);
                }
            });
            return Stato.IN_CORSO;
        } catch (RuntimeException errore) {
            fallito(errore);
            return Stato.FALLITO;
        }
    }

    private void fallito(Throwable errore) {
        Log.error("Aggiornamento manuale delle condizioni di pagamento non riuscito", errore);
        stato = Stato.FALLITO;
    }
}
