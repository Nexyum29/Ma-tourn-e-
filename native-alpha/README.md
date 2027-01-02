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

## Bêta 5 – recherche et accès routier
Restauration de l’autocomplétion des POI IGN (format x/y), en plus du géocodage IGN et de l’API Recherche d’entreprises. Correction du code postal présent dans les métadonnées mais absent du libellé, du filtre départemental, de la séparation enseigne/commune, du filtre de coordonnées et de la couleur historique `sky`. Le répertoire local ne fabrique pas de coordonnées. Cache mémoire court. Tests synthétiques et un test de contrat réseau sur des lieux publics en CI; aucune donnée de livraison réelle.
Le guidage et les tracés passent désormais par l’API publique de calcul d’itinéraire Géoplateforme IGN (OSRM BD TOPO, Valhalla en secours si disponible), en voiture et au plus rapide. Route réelle requise; pas de ligne droite simulant une route. L’alternative la plus courte est demandée après affichage de la route principale et n’est proposée que si différente. Respect des limites d’appel et des unités de réponse. En attendant le serveur matriciel dédié, l’optimisation propose un ordre à partir d’une estimation locale puis vérifie la durée réelle de chaque portion par l’IGN; compare l’ordre groupé précédent si disponible et indique que l’ordre est estimé. Ce n’est pas une optimisation matricielle routière intégrale. Pas de recours au serveur OSRM de démonstration réservé aux usages raisonnables non commerciaux. La V29.3 reste séparée et aucune publication production n’est faite. Pour Google, enregistrer le paquet de test `fr.matournee.app.nativealpha` et son SHA-1 dans le même projet Firebase, sans modifier l’application principale.


## Bêta 6 – récupération de la Bêta 5 et recherche partielle
Le précédent test Android a validé le guidage IGN et un circuit à trois points, mais la construction de l'APK a échoué et le test de recherche par préfixe a échoué. Les noms locaux connus sont développés seulement si le préfixe est suffisamment long et non ambigu dans le secteur sélectionné. Les coordonnées restent obtenues auprès du géocodage ou de l'annuaire officiel, jamais inventées. L'annuaire demande uniquement les établissements et sièges nécessaires, accepte les coordonnées textuelles documentées et complète le libellé avec le code postal connu. Le test de préfixe passe avant la requête complète pour contrôler le démarrage sans cache. La signature et le package Android sont conservés. Version de test isolée de main.


## Bêta 7 – Super U et départ GPS
Recherche : ajout du SIRET public vérifié de Super U Pleyber-Christ (33864748000049), résolution dans l'annuaire officiel, sans inventer de coordonnées. Les établissements inactifs et hors code postal sont exclus. Un test réseau dédié vérifie le résultat dans la recherche normale. GPS : actualisation de la mesure jusqu'à 12 secondes si la position n'est pas fraîche, et, pour préparer une tournée à l'arrêt, proposition explicite d'un départ approximatif jusqu'à 250 m (mesure de moins de 30 secondes). La navigation reste limitée à une mesure récente et précise de 65 m. Tests des deux politiques. Aucun changement de compte, de données ni de signature.


## Bêta 8 – grandes tournées et refus IGN 400
Le calcul routier traite des lots de cinq portions, les fractionne sur une erreur de requête ou de réponse de lot et conserve chaque arrêt. Les livraisons à la même coordonnée conservent une durée de trajet nulle; aucune route fictive n'est dessinée à partir d'une erreur. Limitation stricte du débit et du nombre de tentatives. Si les deux moteurs officiels refusent une portion, l'application indique les deux points concernés. Un ordre groupé existant peut être vérifié comme alternative uniquement si les contraintes sont respectées et le tracé complet. Tests de découpage (120 arrêts), doublons, quotas et index d'erreur, ainsi qu'un circuit réseau de 28 arrêts sur des points publics. La navigation et les comptes restent sur le même package/signature.

## V30 RC1 — identité visuelle native
Cinq palettes historiques (Hent Mat, Glacier, Sable, Midnight, Contraste Pro), choix automatique selon Android, aperçu et préférence locale par compte. Recoloration du style vectoriel natif sans recréer la carte ni le guidage, satellite intact. Boutons et panneaux harmonisés ; arrêts terminés grisés dans la liste, réouverture et ordre manuel depuis la fiche. Moteurs de recherche, GPS et routage Bêta 8 inchangés hors identification de version. RC1 reste un APK de test : vérifier en conditions réelles avant une publication publique.

## V30 RC2 — retour à l'ergonomie V29.3
Navigation principale à partir du menu flottant, identité et commandes cartographiques flottantes, panneau de tournée à trois niveaux (appui ou glissement), recherche dans la liste et déplacement par poignée maintenue (entre lignes visibles), aperçu du trajet routier vérifié, recherche en série avec ajout rapide (confirmation si adresse approximative ou doublon), Bretagne par défaut et extension France, raccourcis de priorité et départ immédiat, HUD de navigation compact, vitesse et arrivée estimée au prochain arrêt, menu historique réutilisable avec carte des positions et statistiques locales par période. Réglages d'affichage, couleur des nouveaux arrêts et vue 2D enregistrés sur l'appareil. Les archives nouvelles conservent les contraintes et couleurs, sans modifier la base existante. Pas de tracé historique inventé. Les tests UI et Room couvrent les nouvelles actions. Le moteur IGN de recherche/routage demeure le même ; seule la restriction régionale par défaut est réintroduite. RC2 reste destinée aux essais internes, pas une version publique finale.

## V30 RC3 — animations et retour des outils
Animation native Hent Mat au démarrage (plafonnée pour ne pas bloquer l'accès), orbite d'optimisation et étapes réelles IGN, transition GPS, déplacement animé de lignes, panneau et fenêtres, palette animée et indicateur de synchronisation. Bulles : création libre/tap, déplacement des sommets, ordre et suppression individuels; catalogue Etalab des 323 codes postaux bretons avec sélection par carte/liste/département + saisie manuelle. Les repères ne délimitent pas les territoires. Avis de vitesse OSM facultatif uniquement sur limites numériques non conditionnelles et géométrie non ambiguë, jamais une vitesse estimée; signalisation prioritaire. Mode arrivée paramétrable. Préférences visuelles synchronisables (champ optionnel pour lecture des anciennes sauvegardes); les éditions RC2 ne doivent pas être utilisées simultanément avec RC3 après cette extension. Reconstitution historique des portions traitées à la demande (pas d'enregistrement GPS exact). Mise à jour native proposée à partir des seules préreleases taguées native-v30-buildN; ouverture du téléchargement Android puis installation manuelle. La V29.3 reste séparée et sa release latest est conservée. Aucun changement de Firebase ni du paquet/signature. Validation sur téléphone, qualité OSM locale, 3D, fluidité et parité exhaustive encore nécessaires.

### RC4 — retours terrain
- Recherche directement dans le panneau, alias Super U de Plestin-les-Grèves.
- Panneau superposé à une carte de dimensions stables, glissement suivi du doigt.
- Palette sur une ligne, fiche compacte et clôture illustrée.
- Reprise explicite depuis l'historique, avec archivage de la tournée actuelle après confirmation.
- Calcul routier par deux lots indépendants au maximum, vérification du tracé conservée ; le trajet initial n'est plus vérifié systématiquement uniquement pour afficher un gain.
- La durée réelle reste fonction du réseau, du nombre d'arrêts et du service IGN.



## V30 RC5 (build 14)
- Panneaux redimensionnables depuis les surfaces libres, commandes de tournée fixes et listes indépendantes. Les actions de livraison restent réservées au guidage.
- Recherche par préfixe à partir de trois caractères, normalisation Saint/Sainte, résolution locale des communes et cache court de résultats vérifiés.
- Guidage : suivi caméra ajusté à la cadence GPS, estimation adaptative à partir de la progression observée, itinéraires alternatifs sélectionnables sur la carte, animation d’arrivée et bilan de fin de tournée.
- Calcul routier : lots jusqu’à huit portions, cache mémoire de cinq minutes des réponses valides, division adaptative en cas de rejet.
- Notifications : restauration après autorisation Android, accès aux réglages de notification. Aucun contournement des choix système.
- Limites : la couverture des entreprises dépend des index publics ; pas de trafic temps réel fiable intégré dans cette version. Fluidité, ETA et ergonomie restent à valider sur téléphone et tournées réelles de test.


## V30 RC6 (build 15)
- Regional searchable POI catalogue: standalone, public OpenStreetMap Bretagne extract (ODbL), catalogue regenerated by the CI workflow and queried through a compressed read-only SQLite FTS4 index, with name, brand, activity aliases, public business address if tagged and approximate-location labels where applicable; no guarantee of comprehensive commercial coverage. Source files distributed alongside APK under their source licences. See geodata-attribution.txt.
- National searches preserve meaningful activity terms and use a bounded legal activity/address fallback, verified aliases, strict name/activity relevance, actual street numbers and selected postcode filtering. Search results from the local catalogue are available before network responses.
- Postcode layer: indicative groupings of commune contours from API Découpage administratif (https://geo.api.gouv.fr/decoupage-administratif/communes), not official postcode boundaries; where codes overlap use the list. Retain normal map pan/zoom and selected green sectors.
- Separate tour/general settings; hide Optimize after a valid route. Fixed Optimize reappears when the route is invalidated.
- GPS: interpolate only display marker between fixes, camera follows at constant speed. Guidance and rerouting still use actual fixes; road testing required.

### Native RC7 – navigation
- One bounded display interpolation clock drives arrow and camera; no predicted position feeds actual navigation. GPS fused samples preferred while fresh, with GNSS/network fallback. Target 30 frames/s during motion, no continuous render loop when stationary; device performance remains to be verified.
- Dynamic speed/turn zoom, lower-third arrow framing, 55° perspective in the selected 3D mode; 2D preference retained. Distinct Hent Mat map palette, wider selected/alternate path, compact speed and limit block and delivery panel.
- Compare validated IGN OSRM and Valhalla fastest car routes, choose lowest provider duration, retain a geometrically different alternative where available; optional shortest route only if no second geometry. No traffic source or claimed live traffic, no guarantee of matching Google Maps.
- Current road and next meaningful maneuver, per-step provider travel duration if complete, adaptive ETA and earlier deviation detection. GPS launch only after completed optimization; manual modification invalidates the plan.

### V30 RC9 — validation terrain
- Résultats de recherche affichés progressivement ; TomTom démarre après un court délai si les fournisseurs publics n'ont pas donné assez de professionnels pertinents.
- Carte : calcul des collisions allégé, cadence adaptative à l'arrêt et en cas de chauffe importante ; aucune extrapolation GPS.
- Arrivée : signal à proximité avec un GPS récent et précis, même si le trajet est indisponible pour un arrêt très proche. Animation 4 s, une fois par arrêt/session.
- Notifications : accès aux réglages en cas de refus Android, actions existantes inchangées.
- ETA : priorité aux durées TomTom déjà calculées avec trafic ; optimisation locale hors du thread d'interface.
- À confirmer sur téléphone : fluidité, température, visibilité des notifications et ETA en conditions réelles. Pas encore de mise à jour périodique du trafic ni de matrice TomTom pour l'ensemble de la tournée.
- Optimisation RC9 : un premier tracé réel étalonne les temps routiers orientés ; un autre ordre est calculé si un gain est plausible, puis vérifié sur la route. Le meilleur planning réel est retenu, en respectant les priorités, zones et horaires. Au maximum un deuxième parcours complet. Une vraie matrice routière globale reste préférable à terme.

### V30 RC10 — préparation et navigation
- Préparation de la tournée pendant la saisie, uniquement dans l'application visible et hors GPS. Cache mémoire temporaire de portions routières exactes et orientées, réutilisation des séries inchangées après un ajout, un retrait ou un léger déplacement du départ. Jusqu'à 42 lots préparatoires par 30 minutes, 8 par passe et un lot simultané. L'ordre n'est jamais enregistré avant validation explicite.
- L'ordre final réutilise un plan préparé seulement si tous les arrêts, contraintes et horaires restent compatibles ; le départ GPS modifié est revérifié. Sinon calcul normal. Les gains sont affichés seulement face à un autre parcours réellement vérifié.
- Affichage : logo agrandi dans le même bandeau, tracé bleu plus fin en vue générale et adaptatif, hermines plus petites à distance, sélection de fiche contrastée et distance totale visible.
- Navigation : nouvelles vérifications TomTom espacées d'au moins six minutes, sur les longues portions en mouvement et loin d'une manoeuvre, au plus huit par jour dans le processus. Aucun remplacement d'une alternative choisie manuellement ; le trajet existant reste disponible si la requête échoue. Entrée client mémorisable explicitement à l'arrêt, avec localisation précise, sur cet appareil (pas encore synchronisée).
- Clients au même point gardés ensemble si cela ne dégrade pas l'ordre valide et si leurs contraintes le permettent, sans fusion de dossiers.
- Tests terrain requis : délai réel après une saisie de 80–120 clients, confort carte et GPS, chaleur, et disponibilité du trafic. Matrice routière complète non intégrée.

### V30 RC11 — reprise des tournées
- Relance explicite après reprise de l’historique (après publication de la liste Room), restauration cloud et ouverture d’une tournée active. Aucun ordre ni statut modifié par la préparation.
- Déclenchement immédiat d’une liste chargée avec position de départ exploitable; le délai de saisie reste pour les éditions. Une tournée chargée peut consommer jusqu’à la limite roulante existante de 42 lots par 30 minutes, au lieu de huit par passage; une requête à la fois, pause en cas de quota/erreur, reprise après temporisation. Ligne de progression explicite séparée du compteur d’arrêts.
- Annulation du calcul obsolète lors d’une modification; le cache des portions validées reste disponible. L’optimisation finale valide toujours départ, contraintes et ordre exacts. Durées réelles à confirmer sur téléphone.

### V30 RC12 — horaires et itinéraires bis
- Liste GPS : heure d’arrivée estimée pour chaque client, en utilisant le temps restant réel du guidage vers le prochain arrêt, les portions routières vérifiées lors de l’optimisation et les durées/contraintes de service. Les portions restent connues après le marquage d’un client. Si la liste est modifiée et une liaison n’est plus connue, l’heure correspondante reste indisponible jusqu’à réoptimisation; aucune durée routière n’est inventée.
- Itinéraires alternatifs : bulle sélectionnable sur une portion distincte et visible du trajet bis, différence signée des durées fournisseur issues du même calcul (pas une fausse comparaison avec un parcours complet). La bulle est masquée si la carte est trop petite ou si aucun emplacement distinct n’est visible. Les lignes restent sélectionnables. Pas de nouvelle requête réseau ni animation permanente; validation visuelle sur téléphone nécessaire.

### V30 RC13 — validation rapide et marqueurs stables
- Après une préparation réellement prête, validation sans re-demander le départ pour de très petits écarts GPS stationnaires (au plus 25 m, selon précision et vitesse). Le départ du plan reste le point réellement vérifié; le GPS de guidage repart de la position réelle fraîche. Une position différente, des contraintes changées, une préparation périmée ou la réoptimisation en route nécessitent toujours leurs vérifications.
- L’état « Tournée préparée » correspond à une préparation réutilisable sans nouvelle vérification du départ; sinon indication explicite « départ à vérifier ». Mesure du délai de calcul et du nombre de lots à vérifier (pas un compteur HTTP), détail de la phase dans l’animation. Le temps ne comprend pas une éventuelle recherche GPS préalable.
- Hermines rendues par une couche SymbolLayer du moteur MapLibre, au lieu de recalculer leur placement dans une vue Android indépendante à chaque mouvement. Les clients aux coordonnées identiques gardent des décalages stables et restent sélectionnables; en cas de superposition les touches successives font défiler les clients. Mode de secours local conservé si installation de couche impossible. Carte en manipulation manuelle jusque 45 images/s uniquement sans contrainte thermique; retour au budget normal ensuite. Le rendu et le temps de calcul sur le téléphone doivent être vérifiés.

### V30 RC14 — préparation progressive sans verrou de 30 minutes
- La « limite réseau » RC13 était une réserve locale de 42 lots par 30 minutes, pas un diagnostic provenant d'IGN. Elle devient une réserve de 42 requêtes HTTP préparatoires, rechargée progressivement (environ une toutes les 43 secondes, même débit de recharge à long terme). Les vrais appels et replis moteur sont comptés, pas les réponses du cache. Les 24 dernières requêtes restent réservées à la tournée complète pendant les ajouts successifs; après 15 s sans modification, ou pour une tournée restaurée, elles deviennent accessibles. Les limites et pauses du fournisseur restent en vigueur, aussi pour le bouton Optimiser; les deux formats de Retry-After sont honorés. Aucun changement de compte, de facturation, de clé ni de fournisseur.
- La première proposition routière entièrement mesurée reste disponible comme préparation partielle si le calcul optionnel de comparaison est interrompu. Les lots déjà validés restent réutilisables. Les états différencient réserve locale (prochain lot) et temporisation du serveur. L'optimisation explicite reste possible sans attendre la réserve spéculative.
- Pour les tournées avec horaires, un décalage d'horloge de quelques minutes n'invalide plus automatiquement le plan : les horaires sont réévalués sur les routes réellement mesurées; une nouvelle fermeture ou augmentation du retard nécessite de revoir l'ordre. Expiration, changements de contraintes, précision du départ et validation explicite sont conservés.
- À vérifier en conditions réelles : reprise des tournées, rapidité après plusieurs modifications et quotas du fournisseur. Le temps de calcul reste variable selon les portions non vérifiées et la disponibilité du réseau.

### V30 RC15 — calcul réellement continu pendant la saisie
- Une édition de liste n'annule plus une réponse routière déjà en cours. Chaque portion finie reste dans le cache mémoire, puis un marqueur de révision arrête l'ancien calcul avant la requête suivante. La liste actualisée repart après un délai de groupement de 500 ms maximum, en dehors des vraies erreurs réseau. Suppression de la réserve de 24 requêtes et des temporisations de 15/25 secondes.
- Le bouton Optimiser reprend une préparation active si les arrêts, contraintes et le départ correspondent, au lieu de recommencer les mêmes appels; la réserve locale ne limite plus le calcul promu. Le contrôle final de la liste, du départ et des itinéraires réels, la sélection d'un meilleur ordre et l'écriture explicite restent indispensables.
- Sans GPS précis, les liaisons entre clients peuvent être préparées provisoirement en partant du premier arrêt; la tournée ne sera pas marquée prête avant validation d'un départ réel. Une ancienne séquence de clients sert de candidat à la nouvelle optimisation après une insertion, sans forcer cet ordre.
- Réserve locale de 42 appels effectifs, recharge d'un appel toutes les 5 secondes. La limitation partagée à un départ de requête toutes les 300 ms et la pause HTTP 429 restent inchangées. Documentation fournisseur : https://www.data.gouv.fr/dataservices/api-geoplateforme-calcul-ditineraire (limite publiée de 5 requêtes/seconde/IP). Pas de changement d'abonnement, de clé ni de fournisseur; les erreurs non liées à un quota sont reprises après un délai progressif de 8 à 60 secondes.
- Le cache reste temporaire, l'ordre peut changer et les portions non vérifiées nécessitent encore un appel au serveur. Les tests simulent des modifications pendant un calcul et des tournées chargées ; le débit réel sur le téléphone dépend du réseau et des adresses.

### V30 RC16 — recherche et réglages épurés
- Fusion prudente des alias d'un établissement (enseigne, historique et relais nommé) à adresse compatible et distance proche ; les adresses seules et établissements distincts restent disponibles.
- Conserve les favoris, entrées mémorisées, attribution OSM, et les alias au fil des réponses successives. Aucun arrêt déjà ajouté n'est supprimé.
- Réglages de tournée en cinq lignes : départ, arrivée, durée +/- par arrêt, secteur et autres réglages (couleurs, codes, zones, archivage). Un clic ouvre les choix de départ/arrivée, et le secteur ouvre son sélecteur. Appliquer reste visible.
- Ne pas réinitialiser une optimisation valide lorsqu'aucun réglage n'a changé.

### V30 RC17 — compte, paramètres et identité visuelle
- Menu latéral : logo de 78 dp avec marge interne recadrée, icônes cohérentes.
- Mon compte : profil, modification du prénom, synchronisation et sauvegardes repliables, déconnexion avec confirmation. Connexion Google/e-mail et protections Firebase inchangées.
- Paramètres d'application : apparence, carte, navigation, notifications et à propos. Les réglages principaux restent visibles ; carte et navigation se déplient sur demande. Retour depuis les thèmes vers les paramètres.
- Aucun changement des paramètres de tournée, du routage, ni de la signature.
