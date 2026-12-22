-- MySQL: eseguire nel database di autenticazione auth, NON nel SQL Server aziendale.
-- Stessa struttura delle altre voci: PERMISSION -> ROLE_PERMISSION -> JWT permissions.
-- Il permesso consente consultazione delle scorte e creazione di ordini fornitore.
-- Assegnazione iniziale ad Admin, modificabile dalla gestione permessi.
-- Script rieseguibile: non duplica permessi o associazioni e non modifica quelli esistenti.
-- Dopo l'esecuzione gli utenti devono rifare il login per aggiornare il JWT.
USE auth;
START TRANSACTION;

INSERT INTO PERMISSION (NAME, DESCRIPTION)
SELECT 'riordino_magazzino.view', 'Consente consultazione scorte e creazione ordini di riordino magazzino'
WHERE NOT EXISTS (
    SELECT 1 FROM PERMISSION WHERE NAME = 'riordino_magazzino.view'
);

INSERT INTO ROLE_PERMISSION (ROLE_ID, PERMISSION_ID)
SELECT r.ID, p.ID
FROM ROLE r
JOIN PERMISSION p ON p.NAME = 'riordino_magazzino.view'
WHERE r.NAME = 'Admin'
  AND NOT EXISTS (
      SELECT 1 FROM ROLE_PERMISSION rp
      WHERE rp.ROLE_ID = r.ID AND rp.PERMISSION_ID = p.ID
  );

COMMIT;

SELECT p.ID, p.NAME, p.DESCRIPTION, r.NAME AS RUOLO
FROM PERMISSION p
LEFT JOIN ROLE_PERMISSION rp ON rp.PERMISSION_ID = p.ID
LEFT JOIN ROLE r ON r.ID = rp.ROLE_ID
WHERE p.NAME = 'riordino_magazzino.view'
ORDER BY r.NAME;
