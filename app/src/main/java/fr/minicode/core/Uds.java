package fr.minicode.core;

/** Libellés UDS et noms usuels des calculateurs gamme F / MINI F5x. */
public final class Uds {
    private Uds() {}

    public static String nrcName(int nrc) {
        switch (nrc) {
            case 0x10: return "refus général";
            case 0x11: return "service non supporté";
            case 0x12: return "sous-fonction non supportée";
            case 0x13: return "longueur ou format incorrect";
            case 0x22: return "conditions non remplies (contact mis ? moteur ?)";
            case 0x31: return "donnée hors plage / non supportée";
            case 0x33: return "accès sécurisé requis";
            case 0x7E: return "non supporté dans cette session";
            case 0x7F: return "service non supporté dans cette session";
            default: return String.format("code 0x%02X", nrc);
        }
    }

    /** Noms indicatifs : l'affectation exacte dépend du modèle et des options. */
    public static String ecuName(int a) {
        switch (a) {
            case 0x01: return "ACSM (airbags)";
            case 0x10: return "ZGW (passerelle)";
            case 0x12: return "DME/DDE (moteur)";
            case 0x18: return "EGS (boîte auto)";
            case 0x29: return "DSC (freinage/stabilité)";
            case 0x30: return "EPS (direction)";
            case 0x40: return "BDC/FEM (carrosserie)";
            case 0x60: return "KOMBI (combiné)";
            case 0x63: return "HU (multimédia)";
            case 0x64: return "PDC (radars de recul)";
            case 0x78: return "IHKA (climatisation)";
            default: return "calculateur";
        }
    }

    public static String ecuLabel(int a) {
        return String.format("0x%02X  %s", a, ecuName(a));
    }
}
