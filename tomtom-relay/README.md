# Relais TomTom — Hent Mat RC8

Relais REST limité à deux opérations (trajet routier et recherche de lieux professionnels) pour éviter d'intégrer la clé TomTom dans l'APK. Aucun serveur permanent nécessaire.

## Déploiement (Cloudflare Workers Free)

1. Créer un compte Cloudflare et activer Workers Free, sans carte bancaire ni option payante.
2. Choisir le sous-domaine workers.dev du compte. Aucun nom de domaine à acheter.
3. Vérifier l'offre et les quotas réels dans MyTomTom. La clé de test était présentée comme Evaluation ; vérifier que son usage est autorisé pour cette application avant diffusion.
4. Dans GitHub Actions, utiliser un secret Cloudflare à permissions minimales (Workers Scripts Edit sur le seul compte choisi) et l'identifiant du compte. Déployer depuis ce dossier avec Wrangler, en utilisant le fichier wrangler.toml.
5. Ajouter deux secrets Worker côté serveur (pas dans le dépôt) : TOMTOM_API_KEY et ALLOWED_UIDS (identifiants Firebase Auth autorisés, séparés par des virgules). Aucun accès tant qu'ils ne sont pas définis. Le jeton Firebase signé doit en outre appartenir au projet hent-mat, être frais et avoir une adresse vérifiée.
6. Appeler /health, vérifier ready=true ; vérifier qu'une requête anonyme de routage renvoie 401. Tester ensuite depuis un compte autorisé avant d'intégrer l'URL dans l'APK.

Ne jamais transmettre les secrets dans le chat, les logs, une URL publique ou les sources. La clé est ajoutée aux secrets Worker via Wrangler, sur entrée standard, ou le tableau de bord. N'ajouter aucune donnée de livraison à la télémétrie. Autoriser les identifiants individuellement ; retirer un UID retire immédiatement l'accès (après déploiement du secret modifié).

## Limites initiales choisies pour le test

- Route: 160 appels/utilisateur/jour, 500/app/jour, 10 000/app/mois.
- Recherche professionnelle: 120/utilisateur/jour, 300/app/jour, 6 000/app/mois.
- Compteurs UTC et stockage atomique Durable Object SQLite; aucun stockage des coordonnées ou recherches.
- Zone géographique initiale : France métropolitaine.
- Le quota réellement disponible dépend de l'offre TomTom : ces limites ne sont pas une garantie de gratuité. Ne pas activer de forfait payant ni de rechargement automatique.
- En cas d'échec, l'application devra se replier sur IGN et ses index locaux. Les données de trafic sont estimées, pas une preuve de l'état réel de la chaussée.
- Les jetons Firebase sont vérifiés par signature, émetteur, audience, expiration, UID, vérification de l'adresse ; révocation globale Firebase non consultée par requête. La liste blanche des UID constitue le contrôle d'accès supplémentaire.
- Pas de cache persistant de résultats TomTom. Vérifier les conditions d'affichage, l'attribution et les droits de l'offre avant diffusion.

## Tests

`node --test worker.test.mjs`

Le test contractuel amont est exécuté par CI avec la clé GitHub déjà existante. Il ne contient que des coordonnées de centres de communes publiques et des noms génériques de commerces. Les réponses et la clé ne sont pas journalisées.


## Relais v2 — validation Firebase complémentaire
La vérification RS256 locale reste prioritaire. En cas d'échec, un jeton de forme
valide, du projet Hent Mat (iss/aud corrects) et correspondant au mode d'accès
autorisé est soumis à Identity Toolkit (accounts:lookup) par HTTPS. Le service
Firebase doit confirmer une identité identique, non désactivée, et une adresse
vérifiée. Aucun échec ou jeton non signé ne suffit à obtenir un trajet. Le
relais ne journalise ni jetons ni réponses Firebase. Le code contient le même
identifiant de client Firebase public que l'APK, pas de clé TomTom.

`ALLOWED_UIDS` reste fermé par défaut. La valeur spéciale `ALL_VERIFIED` permet,
uniquement après décision du propriétaire, d'autoriser tous les comptes Firebase
de ce projet ayant une adresse vérifiée, sans accès anonyme et sans modifier les
quotas. Ce mode peut être annulé en remettant uniquement l'UID pilote. Le mode
ouvert permet également à de nouveaux inscrits vérifiés d'utiliser leur quota.
Le test initial avec un ID token invalide contre Identity Toolkit a renvoyé HTTP
400 INVALID_ID_TOKEN. La validation terrain d'une session réelle reste nécessaire.

## Relais v5 — correction des erreurs réseau Cloudflare
Un test dans l'aperçu du Worker a établi que les appels externes avec
`redirect: "error"` échouaient, tandis que `redirect: "manual"` fonctionnait.
Le relais ne suit désormais aucune redirection et rejette explicitement les
réponses 3xx ou redirigées. Les délais bornés et le cache de clés publiques
terminées évitent les I/O partagées entre requêtes. Le diagnostic ne contient
que des catégories d'erreur, sans données personnelles ou secrets.
Test d'aperçu : JWKS Firebase HTTP 200, jeton volontairement invalide refusé
par Identity Toolkit HTTP 400, trajet TomTom public HTTP 200 avec itinéraire.
Aucun contournement de la vérification Firebase et aucun changement de quota.

## Préparation Play — nettoyage des compteurs identifiants (non déployé)
Proposition sur la branche Play : la prochaine échéance UTC est programmée par
Durable Object dès qu'un compteur utilisateur est enregistré. À l'échéance, le
compteur individuel est purgé même sans nouvelle demande ; les totaux de
projet mensuels sont conservés sans UID. Une échéance retardée ne réinitialise
pas les quotas de la journée en cours. Les alarmes peuvent être retardées ou
réessayées ; ne pas promettre une suppression à la seconde exacte.
Le premier appel ou une maintenance autorisée est nécessaire après un futur
déploiement pour effacer les anciens compteurs ou programmer l'alarme.
Tests unitaires sur stockage simulé : réussi. À vérifier sur un Durable Object
de test avant tout déploiement. Aucun nouveau quota ni service payant activé.
