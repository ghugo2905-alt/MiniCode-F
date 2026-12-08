# MiniCode F — diagnostic ENET BMW / MINI gamme F (lecture seule)

Appli Android pour F56 et autres modèles gamme F, via câble ENET + adaptateur USB-C/Ethernet
(ou adaptateur Wi-Fi ENET).

## Ce que fait la version 0.1
- Détecte l'adaptateur Ethernet USB-C (ou le Wi-Fi ENET) et y lie tout le trafic : rien ne passe par la 4G.
- Trouve la passerelle ZGW automatiquement (UDP 6811), ou IP saisie à la main.
- Lit le VIN, liste les calculateurs (scan rapide ou complet).
- Lit les défauts de tous les calculateurs, permet d'effacer ceux d'un calculateur (avec confirmation).
- Partage un rapport texte.

## Sécurité
- `SafetyGuard` filtre **chaque** requête avant envoi. Seuls 0x22 (lecture), 0x19 (lecture défauts),
  0x3E (présence) passent. 0x14 (effacement défauts) exige une confirmation à usage unique.
- Écriture de codage, routines, flash, accès sécurisé, reset, changement de session : **bloqués**.
- Seules les adresses IP locales sont acceptées. Aucune dépendance externe, aucune donnée envoyée ailleurs.

## Compiler sans PC
Créer un dépôt GitHub, y envoyer ce dossier : l'onglet **Actions** compile l'APK
(artefact `MiniCode-F-apk`), à installer sur le téléphone.

## Réglage du téléphone (obligatoire avec le câble)
La voiture ne distribue pas d'IP. Mettre l'Ethernet en IP statique `169.254.250.250`, masque `255.255.0.0`
(Samsung : Paramètres → Connexions → Autres paramètres → Ethernet).

## Tests
`tools/fake_zgw.py` simule une passerelle ; `tools/CoreTest.java` teste le protocole et le garde-fou.
