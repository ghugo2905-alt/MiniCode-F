package fr.minicode.core;

/**
 * Garde-fou central : TOUTE requête UDS passe ici avant d'être envoyée.
 *
 * Liste blanche stricte. Tout ce qui pourrait modifier un calculateur est refusé
 * au niveau du transport, quoi que fasse l'interface :
 *   - 0x2E WriteDataByIdentifier, 0x31 RoutineControl, 0x34-0x37 téléchargement/flash,
 *   - 0x27 SecurityAccess, 0x10 changement de session, 0x11 reset ECU,
 *   - 0x28 / 0x85 coupure de communication / DTC, 0x2F contrôle d'actionneurs, 0x3D écriture mémoire.
 *
 * Seule exception d'écriture : 0x14 (effacer la mémoire défauts), uniquement avec un jeton
 * de confirmation créé après validation explicite par l'utilisateur, à usage unique.
 */
public final class SafetyGuard {

    /** Jeton à usage unique, créé par l'interface après la double confirmation. */
    public static final class ClearDtcConsent {
        private boolean used;
        synchronized boolean consume() {
            if (used) return false;
            used = true;
            return true;
        }
    }

    private SafetyGuard() {}

    public static void check(byte[] uds, ClearDtcConsent consent) {
        if (uds == null || uds.length == 0) throw new SecurityException("Requête vide refusée");
        if (uds.length > 64) throw new SecurityException("Requête trop longue refusée");
        int sid = uds[0] & 0xFF;
        switch (sid) {
            case 0x22: // ReadDataByIdentifier : lecture seule
                if (uds.length < 3 || (uds.length - 1) % 2 != 0)
                    throw new SecurityException("Format 0x22 invalide");
                return;
            case 0x19: // ReadDTCInformation : lecture seule
                if (uds.length < 2) throw new SecurityException("Format 0x19 invalide");
                int sub = uds[1] & 0x7F;
                if (sub != 0x01 && sub != 0x02 && sub != 0x04 && sub != 0x06 && sub != 0x0A)
                    throw new SecurityException(String.format("Sous-fonction 0x19 %02X non autorisée", sub));
                return;
            case 0x3E: // TesterPresent
                if (uds.length != 2 || (uds[1] & 0x7F) != 0x00)
                    throw new SecurityException("Format 0x3E invalide");
                return;
            case 0x14: // ClearDiagnosticInformation : seulement avec consentement explicite
                if (uds.length != 4) throw new SecurityException("Format 0x14 invalide");
                if (consent == null || !consent.consume())
                    throw new SecurityException("Effacement des défauts refusé : aucune confirmation utilisateur");
                return;
            default:
                throw new SecurityException(String.format(
                        "Service UDS 0x%02X bloqué : l'application est en lecture seule", sid));
        }
    }
}
