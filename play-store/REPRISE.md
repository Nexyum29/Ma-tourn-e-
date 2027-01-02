# Hent Mat — préparation Play Store

## Référence et état
- Base Android V30 RC17 : commit 96b94d98739a29f6e681b57bb552688ac09bc168 sur v30-rc8-staging (APK signé version 27).
- Branche GitHub play-store-preparation créée à partir de cette base.
- Premier commit Play Store publié sur la branche de préparation (pas en production) : 9cbcbd7ff23e9a89735952e03ac7b2888b2c3846. Run 53310623690, job bundle terminé avec succès (AAB NON SIGNÉ, artifact 18470594394). Test UI et captures à vérifier. Seuls les fichiers modifiés ont été appliqués après comparaison avec RC17.
- Suppression du compte en libre-service : code local prêt en mode DÉSACTIVÉ, 8 tests simulés réussis. Les règles Firebase, l'intégration réelle (comptes de test) et la purge des identifiants techniques Cloudflare restent à valider avant activation. Aucune suppression en production.
- Paquet fr.hentmat.app confirmé, RC17 conservée. Version de préparation 30.0-beta.1 code 1. Contact public confirmé : ledeunff.florian29@gmail.com. Monétisation : non tranchée.
- Compte Play Console en cours de validation ; aucune publication autorisée.
- Aucun changement Firebase, Cloudflare ou TomTom en production.

## À faire pour Play
1. Vérifier les modifications locales, créer le commit sur la branche dédiée et lancer la compilation Android App Bundle release non signé ; tests unitaires + émulateur ; validation manifeste / SDK 36 / vérification des bibliothèques natives 16 KiB et alignement ZIP via bundletool.
2. Préparer Play App Signing et une clé d'importation neuve distincte du certificat debug. Ne jamais déposer la clé privée dans GitHub en clair. Valider le stockage et la sauvegarde avec Florian.
3. Enregistrer fr.hentmat.app dans Firebase, configurer SHA-1 et SHA-256 du certificat Play, tester Google. Vérifier restauration RC17 → Play avant toute désinstallation.
4. Mettre en ligne les pages de confidentialité et de suppression après revue ; déployer un mécanisme de suppression effectif, tester avec des comptes jetables (email/Google) puis vérifier suppression des documents state/trips, anciens hmStatsEvents et compte Auth ; verrou meta/deletion empêchant les écritures concurrentes ; nettoyage local et des compteurs identifiants Cloudflare, durée des données techniques, suppression administrateur du verrou après expiration des jetons. Ne pas tester sur le compte de Florian. Le lien dans l'appli doit être valide et la suppression doit être accessible sans réinstaller.
5. Contrôler la conformité des prestataires et attribution, les licences TomTom pour une diffusion publique ; dimensionner le relais. Quotas actuels constatés : route 500/jour projet, 10000/mois projet, 160/jour/utilisateur ; recherche 300/jour projet, 6000/mois projet, 120/jour/utilisateur. Pas d'augmentation non approuvée ; mesurer appels réels par tournée 80–120 colis.
6. Finaliser fiche Play, icône 512 x 512, bannière 1024 x 500 et captures réelles anonymisées. Déclarer les données et le service localisation au premier plan. Vérifier exigence test fermé dans console (12 testeurs pendant 14 jours pour nouveaux comptes personnels selon documentation).
7. Tester installation Play, aucun téléchargement APK hors Play, parcours GPS et migration de données.

## Bugs à reprendre APRÈS la préparation Play Store (retours Florian)
- Fin de tournée : si une destination finale fixe est configurée, ne pas annoncer la fin au dernier client. Après le dernier client, naviguer jusqu'au point de retour ; terminer à l'arrivée effective au retour. Si fin libre, terminer au dernier client. Reprendre correctement après pause, recalcul ou validation du dernier arrêt ; ne pas créer un faux arrêt livré dans les statistiques.
- Position du curseur GPS : l'ancrer plus bas dans la partie visible de la carte, ajuster selon la hauteur du panneau de navigation et afficher davantage de route en avant. Préserver le recentrage manuel et les gestes.
- Itinéraires alternatifs : ne proposer que les variantes vraiment utiles, comparer les trajets du même fournisseur et le trafic actualisé. Masquer un trajet +10 min sans avantage réel. Seuil à tester (non décidé), ne jamais masquer un itinéraire nécessaire si la route principale est indisponible. Garder la sélection directement sur carte et l'écart de temps.

## Reprise suivante — 2 janvier 2027
- Branche Play Store mise à jour : 95972df7dacaac9178977de1d713ac7bd57687ff.
- Premier AAB non signé : run 53310623690, artifact 18470594394. Contrôle paquet fr.hentmat.app, SDK 36, alignements ZIP et ELF 16 Ko réussite ; 70 tests unitaires (0 échec/erreur/skip). 2 tests UI et captures réussite.
- Suppression du compte en libre-service développée mais DÉSACTIVÉE : commit e02199172a53c7209b43b50ee81a883ab0929bbb. Run 53311299629 : tests cœur et règles Firestore sur émulateur réussis. Aucun déploiement. Restent validation E2E dans un projet de test, gestion des identifiants techniques Cloudflare, politique validée, URL publique fonctionnelle, copie locale et vérification Firebase.
- Graphismes : commit 95972df7dacaac9178977de1d713ac7bd57687ff. Icône PNG 512 px RGBA et bannière PNG 1024 × 500 RGB dans play-store/assets/. Captures 320 × 640 de l'émulateur utiles au contrôle mais insuffisantes pour une belle fiche : prévoir vraie tournée de démonstration anonymisée haute résolution.
- Deuxième run 53311299582 en cours lors de la reprise ; l'Android est identique au premier build.
- Question envoyée : état de validation Play Console et autorisation création/stockage sécurisé d'une clé d'importation Play. Ne pas générer ni enregistrer de clé tant que réponse non reçue. Aucune publication en production, RC17 inchangée.

## Reprise suivante — validation du compte et travaux isolés (2 janvier)
- Play Console Nexyum vérifiée directement : Google valide toujours l’identité ; bouton « Créer une application » désactivé. La vérification du téléphone de contact suivra l’identité. Ne pas tenter de contourner.
- Préparation de la signature : workflow distinct, test automatique sur clé jetable, signature réelle manuelle seulement sur un run candidat réussi et un certificat d’importation vérifié. Aucun secret créé, aucun envoi à Google Play. Prévoir sauvegarde chiffrée hors dépôt du PKCS12 et des mots de passe, puis configuration des secrets et de l’empreinte publique. Le workflow manuel devra être rendu déclenchable sur GitHub si la branche par défaut ne l’expose pas.
- Ajout des tests Firebase Auth + Firestore sur émulateurs et réutilisation du même adaptateur que le site. Suppression toujours désactivée; pas de test sur comptes réels.
- Nouveau test Android de démonstration : six arrêts fictifs, écran 1080 × 2160, vraies vues de l’application et vrai calcul routier uniquement (si disponible sur l’émulateur). Les captures sont des éléments à vérifier visuellement, pas des visuels déjà approuvés.
- Préparation de la purge quotidienne des compteurs individuels Cloudflare sur branche Play : alarme UTC, conservation des agrégats mensuels, aucune augmentation des quotas. 13 tests JS locaux réussis (stockage simulé). Vérifier sur Durable Object de test et déclencher la première maintenance avant activation du mécanisme de suppression. Aucun déploiement de ce relais.
