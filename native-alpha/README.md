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

## Bêta 1
Le paquet Alpha reste le même pour la mise à jour, avec migration Room 1→2 sans destruction. Cette itération porte en Kotlin la matrice OSRM, l'optimisation par durée routière sous contraintes horaires et priorités, l'annulation avant enregistrement, les tracés, le guide premier plan et les alternatives sélectionnables, le contrôle d'écart de route, les statuts effectués/absents et leur annulation, l'archivage local des arrêts. Le départ fixe, l'arrivée libre/fixe, la recherche multi-source IGN/Annuaire avec dédoublonnage et références locales, les codes postaux et les horaires sont disponibles. La carte et le moteur ne dépendent pas de JavaScript.
Le service OSRM public reste expérimental, sans garantie de disponibilité; Oracle/serveur propre reste à configurer. La Bêta n'est pas une release de production. Il manque notamment comptes et synchronisation Firebase compatibles avec V29.3, notifications/navigation en arrière-plan, voix, limites de vitesse, import, favoris, dessin des zones, satellite, mémoire clients, mode arrivée, sauvegarde hors connexion et validation terrain.

## Bêta 2
Notifications Android avec accès direct à l'activité, validation du jeton de l'arrêt (une ancienne notification ne peut pas valider le client suivant), service de localisation démarré uniquement en activité visible et limité à une session active; les actions réouvrent Hent Mat. Guidage vocal Android avec mute par défaut. Vue satellite IGN en France, inclinaison 2D/3D simple. Zones polygonales numérotées par ordre de création via touches sur la carte; suppression de la dernière/effacement et optimisation par zone. Pas encore d'édition des sommets ni dessin libre. Tests unitaires zone/jeton et test Android de migration Room (1→2) avec ordre, contraintes, validation unique, archivage.
Aucune diffusion production, aucune migration Firebase. Ne pas utiliser pour la conduite sans validation terrain. Les notifications, la position en arrière-plan, les sources cartographiques et TTS doivent être testées sur un appareil physique.

## Bêta 3
Flèche GPS native proportionnée au zoom, orientation suivant le mouvement et la projection de la carte. Position affichée légèrement rapprochée du trajet seulement si précision, déplacement et orientation mesurés sont cohérents; position brute conservée pour détection d'écart et recalcul. Aucun gyroscope, aucun recalage artificiel à l'arrêt ou avec une mauvaise précision. Tests unitaires de cette politique. Validation sur route indispensable.
Les favoris sont sauvegardés localement, et les arrêts effectués dans les 30 dernières tournées archivées donnent des suggestions récentes/habituelles. Les résultats locaux sont disponibles même sans accès au moteur de recherche réseau; jamais de type professionnel inventé pour un point manuel. Pas de partage ni de synchronisation des favoris à ce stade.

## Bêta 4 – espace compte natif (expérimental)
Connexion Firebase Auth par API officielle REST (email, inscription, vérification, mot de passe oublié), Google Credential Manager préparé (l'application de test Android doit être déclarée avec son paquet et sa signature). Aucun WebView. Jeton de rafraîchissement chiffré par Android Keystore; aucune conservation des mots de passe. Base Room et préférences distinctes pour chaque UID pseudonymisé; ancien espace Bêta local conservé en mode invité. Migration de la V29.3 en lecture seule depuis `users/{uid}/state/current` et ses documents `trips`, uniquement sur demande, si aucun ensemble V30 local/distant ne risque d'être remplacé. Import des arrêts, historiques, points, contraintes, favoris, zones et réglages compatibles; les champs non supportés restent conservés dans l'ancienne sauvegarde. La nouvelle sauvegarde est `state/native-v30` et les archives `trips/native-v30-<sha256>`; aucune écriture dans `current` ni archives V29.3. Les écritures comparent la révision et updateTime; les restaurations refusent les changements locaux non sauvegardés. Journal de restauration dans Room avant application des préférences. La synchronisation automatique est facultative; pas de fusion silencieuse entre versions. Tests Android sur données fictives, aucune authentification ni écriture de production en CI. Les tests de connexion réels mail/Google et Firestore sur téléphone restent indispensables. La suppression de compte reste à porter; ne pas publier sur le Play Store ni remplacer V29.3 avant validation.
