# Hent Mat V30 — Alpha 1
Projet Android natif autonome : Kotlin, Compose, Material 3, MapLibre Android SDK et Room. Pas de WebView, JavaScript, HTML, comptes ni Firebase dans l'Alpha. Le paquet fr.matournee.app.nativealpha est volontairement distinct de fr.matournee.app : il n'utilise ni ne modifie les données ou l'installation V29.3. Ce prototype ne doit pas servir de navigation en production.

## Ce qui est présent
- Écran principal natif avec carte vectorielle OpenFreeMap, crédits visibles, repères hermine d'origine, couleurs, sélection et fiche d'arrêt.
- Position Android au premier plan sur autorisation explicite, recentrage uniquement sur demande, rejet des positions périmées, aucun suivi en arrière-plan.
- Ajout via appui long et confirmation, coordonnées exactes, recherche inverse indicative et facultative.
- Recherche IGN adresses et POI de base, asynchrone et annulable ; pas encore la recherche multi-source / zone complète V29.3.
- SQLite via Room : ajout jusqu'à 150 arrêts, type livraison/ramasse, couleurs et ordre prioritaire, modifications directes, suppression confirmée. Tournées de test uniquement.
- Interface claire/sombre, carte Liberty claire ; thème cartographique Hent Mat complet à porter ensuite.
- Panneau de liste repliable ; pas de recalage automatique hors bouton GPS/aperçu ou sélection de recherche.
- Test unitaire des coordonnées, couleur réservée, politique GPS et filtre symboles.

## Pas encore migré
Comptes, synchronisation, historique, favoris, contraintes horaires, dessins d'optimisation, routage/optimisation, navigation, notifications, import, moteur de recherche professionnel multi-source, thème/3D/satellite complets. La V29.3 demeure la version utilisable pour la livraison. Aucun déploiement sur main/Play Store, aucun changement de GitHub Pages ou de la dernière mise à jour.

## Verification
Le workflow de branche compile et publie un artefact de test (pas une release). Le test sur appareil physique reste indispensable : carte réseau, GPS, gestes, reprise, persistance, petits écrans et thème. Pour limiter les risques, ne pas entrer de vraies adresses de clients dans ce prototype.
