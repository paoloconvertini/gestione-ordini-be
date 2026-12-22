package it.calolenoci.resource;

import jakarta.json.JsonArray;
import jakarta.json.JsonString;
import jakarta.ws.rs.ForbiddenException;
import org.eclipse.microprofile.jwt.JsonWebToken;

final class PermessiJwt {
    private PermessiJwt() {}

    static void verifica(JsonWebToken jwt, String permesso, String messaggio) {
        Object permissions = jwt.getClaim("permissions");
        if (!(permissions instanceof JsonArray array) || array.stream()
                .filter(JsonString.class::isInstance)
                .map(JsonString.class::cast)
                .noneMatch(p -> permesso.equals(p.getString()))) {
            throw new ForbiddenException(messaggio);
        }
    }
}
