# Générateur de portails de consultation d'historiques — Conception

Date : 2026-11-17 · Statut : brouillon à valider

Légende : **[décidé]** = choisi par le porteur du projet · **[proposition]** = choix de conception fait pendant la rédaction, corrigeable.

## 1. Intention

Toutes les entreprises conservent des **données historiques** (contrats arrivés à terme, clients décédés…) qu'elles doivent garder longtemps, consulter ponctuellement et purger quand la réglementation l'impose. Ces données dorment dans des bases existantes, aux structures hétérogènes, sans outil de consultation adapté.

Le produit est un **outil qui se branche sur une base de données existante, quelle qu'elle soit, et en tire automatiquement un portail de consultation** à la navigation rapide et intuitive, **sans développement spécifique par client** **[décidé]**. L'outil est destiné à être commercialisé **[décidé]**.

**Premier cas appliqué : MacifVie** **[décidé]** (appel d'offres « Portail trentenaire », ESF FEV1889). MacifVie attend son portail ; il sera généré par l'outil. Périmètre initial : les adhérents.

### Utilisateurs et situation d'usage [décidé]

- Gestionnaires qui accèdent **de façon exceptionnelle** aux données de contrats arrivés à terme ou de clients décédés, pour **remonter un historique** — ce n'est pas leur cœur d'activité.
- Ils répondent à des **demandes de bénéficiaires ou de notaires**.
- Conséquences : utilisateur occasionnel, qui ne connaît ni l'outil ni la structure des données ; la réponse doit être **fiable**.

### Publics du POC [décidé]

1. **MacifVie** d'abord : un portail navigable sur leurs données, conforme à l'appel d'offres.
2. **Futurs clients** ensuite : prouver que l'outil s'adapte seul à une base qu'il n'a jamais vue.

## 2. Objectifs, non-objectifs, anti-objectifs

**Objectifs**
- S'adapter automatiquement au modèle de données d'une base existante non conçue pour l'outil **[décidé]**.
- Portail utilisable sans formation par un gestionnaire occasionnel.
- Aucune page au-delà de **2 secondes** (exigence AO).
- API : **recherche** d'une ressource selon des paramètres ; **suppression logique** d'une ressource (exigence AO).
- **Purge RGPD autonome** avec **liste des éléments purgés** (exigence AO).
- Livrer à MacifVie le code source de *leur* portail, sans livrer le moteur (voir §4).

**Non-objectifs**
- Saisie ou modification des données métier par le gestionnaire (portail en consultation seule) **[proposition]**.
- Migration / ETL des applications sources vers une base d'archive : l'outil part d'une base existante **[proposition]**.
- Reporting / BI.

**Anti-objectifs** (échec même si « ça marche »)
- Devoir écrire du code pour chaque nouveau client ou chaque évolution du modèle.
- Afficher des noms techniques (`DT_EFF_CTR`) ou des codes bruts à un gestionnaire.
- L'outil modifie la base cliente de façon inattendue.

## 3. Contraintes

- Stack imposée par l'AO : **Java 21 / Spring Boot / PostgreSQL / React 19**.
- Code source remis à MacifVie + présentation du dossier de conception.
- Données personnelles sensibles (décès, bénéficiaires) : RGPD.
- Les données MacifVie ne sont pas encore recensées (« à définir » dans l'AO).

## 4. Approches envisagées

| | Approche | Pour | Contre |
|---|---|---|---|
| A | **Moteur qui interprète le modèle en direct** (une application, écrans construits à la volée) | Démo immédiate sur une base inconnue ; évolutions du modèle visibles sans régénération ; un seul produit | Livrer « le code source » à MacifVie = livrer tout le produit |
| B | **Générateur de code** (un projet Java/React écrit par client) | Colle à la lettre de l'AO | Régénération à chaque évolution ; conflits avec retouches manuelles ; code énorme sur des centaines de tables ; versions clientes qui divergent ; démo lente |
| C | **Moteur = produit, livré sous forme de projet client léger** | Avantages de A ; MacifVie reçoit le code de *son* portail (paramétrage + personnalisations), le moteur reste sous licence | Livraison à faire accepter contractuellement ; moteur à concevoir comme bibliothèque réutilisable |

**Retenue : C [décidé]**, car c'est la seule qui sert à la fois la livraison MacifVie et la démonstration auprès de futurs clients.

## 5. Conception

### 5.1 Vue d'ensemble

```
          Base cliente (existante)                 Base moteur (propre à l'outil)
          ───────────────────────                 ─────────────────────────────
                    │  lecture seule (compte dédié)        métamodèle, paramétrage,
                    │  purge = script remis au DBA         suppressions logiques,
                    ▼                                      journal purges, journal accès
  ┌───────────────────────────────────────────────────────────────┐
  │  MOTEUR (bibliothèque, propriété éditeur)                     │
  │  1. Introspection  →  2. Détection  →  3. Métamodèle enrichi  │
  │  4. API REST générique  ·  5. Purge RGPD  ·  6. Audit         │
  │  7. Composants React génériques (paquet npm)                  │
  └───────────────────────────────────────────────────────────────┘
                    ▲
  ┌─────────────────┴─────────────────────────────┐
  │  PROJET CLIENT (livré au client, ex. MacifVie) │
  │  app Spring Boot + app React qui embarquent    │
  │  le moteur ; paramétrage ; charte ; ajouts     │
  └────────────────────────────────────────────────┘
```

Le métamodèle et toutes les données propres à l'outil vivent dans une **base moteur séparée** : on n'ajoute ni table ni colonne dans la base cliente **[proposition]**. **L'outil n'écrit jamais dans la base cliente** **[décidé]** (la purge passe par un script exécuté par le DBA, §5.5).

**Bases chez MacifVie** : les historiques sont sous **Oracle** **[décidé]**. Le PostgreSQL imposé par l'AO devient la **base moteur** (et la base de démonstration du mode fichiers) **[proposition]** — à confirmer auprès de MacifVie que cette lecture de l'AO leur convient.

### 5.2 Introspection et détection

Le métamodèle peut être alimenté par **deux sources**, interchangeables pour tout le reste du moteur :

- **Mode connecté** : lecture du catalogue d'une base vivante (décrit ci-dessous).
- **Mode fichiers** **[décidé]** : l'outil fonctionne **sans connexion à une base et sans données**, à partir de **scripts SQL de création de tables** (DDL), en **dialecte Oracle en priorité** pour MacifVie **[décidé]**, PostgreSQL ensuite. Il analyse les `CREATE TABLE`, `ALTER TABLE … ADD CONSTRAINT`, `COMMENT ON`, `CREATE INDEX`, avec une bibliothèque d'analyse SQL multi-dialectes (ex. JSQLParser), plutôt qu'en exécutant les scripts dans une base temporaire du même moteur (Oracle et DB2 sont lourds ou soumis à licence) **[proposition]**.
  - Sans données, les détections statistiques (faible cardinalité, volumes pour choisir l'objet central) sont indisponibles : on s'appuie sur noms, commentaires, types et contraintes.
  - Pour montrer quelque chose, le moteur **génère des données fictives plausibles** à partir des types et des liens, chargées dans une base PostgreSQL de démonstration, ce qui fait tourner exactement la même API et le même portail **[proposition]**.
  - Le paramétrage réalisé en mode fichiers est **conservé** lors du passage au mode connecté sur la vraie base.
  - Usage immédiat : avancer sur le modèle MacifVie avant d'avoir accès à leurs données.

1. **Introspection** du catalogue de la base cliente, via l'interface JDBC standard `DatabaseMetaData` complétée par les vues propres à chaque moteur (Oracle : `ALL_TABLES`, `ALL_TAB_COLUMNS`, `ALL_CONSTRAINTS`, `ALL_COL_COMMENTS` ; PostgreSQL : `information_schema` / `pg_catalog`) **[proposition]** : tables, colonnes, types, clés primaires, **clés étrangères déclarées**, index, commentaires.
2. **Détection** par un ensemble de règles enfichables, chacune proposant des éléments avec un niveau de confiance :
   - liens par **contraintes de clé étrangère déclarées** (confiance maximale) ;
   - liens par **convention de nommage** : `%_R_NomTable` (convention MacifVie, issue de l'ESF), et d'autres règles génériques (`<table>_id`, `id_<table>`, préfixes) ;
   - **listes de valeurs** : colonnes à faible cardinalité ou liées à une table de libellés → affichage du libellé (couvre les « énumérés » et « Zetyp » de l'ESF) ;
   - **libellés lisibles** : commentaires de colonnes, sinon nom technique « humanisé » en attendant correction ;
   - candidats **objet central** (table la plus référencée, ex. Personne) et **colonnes de recherche** (noms, dates de naissance, numéros) ;
   - **colonnes de date d'événement** pour la vue chronologique ;
   - **nature de chaque lien : composition ou simple référence** **[proposition]**. Un versement *appartient* à son contrat (composition) ; un bénéficiaire qui est aussi une Personne d'un autre contrat n'est qu'une *référence*. Indices de composition : FK non nulle, `ON DELETE CASCADE`, clé primaire composée incluant la FK. **Par défaut, un lien est une référence** (choix prudent) ; l'administrateur confirme les compositions. Cette notion pilote la suppression logique et la purge (on ne propage jamais à travers une référence) et fait partie du métamodèle dès le lot 1.
3. **Métamodèle enrichi** : le résultat est stocké dans la base moteur. Un administrateur **valide ou corrige** les propositions (libellés métier, liens non déclarés, objets centraux, critères de recherche, colonnes masquées) **sans écrire de code**. Une ré-introspection ne doit jamais écraser une correction manuelle.

Pour le POC, l'édition du paramétrage peut se faire par **fichier (YAML/JSON) exporté/réimporté** plutôt que par un écran d'administration **[proposition]** ; l'écran d'administration est une étape produit ultérieure.

### 5.3 API générique (Spring Boot)

- Tous les identifiants SQL (tables, colonnes) proviennent **exclusivement du métamodèle** (liste blanche) ; les valeurs saisies sont toujours passées en paramètres liés. Jamais de nom de table/colonne venant de la requête HTTP concaténé tel quel.
- Accès en SQL dynamique construit depuis le métamodèle (`JdbcTemplate` ou équivalent), pas d'entités JPA **[proposition]**.
- Points d'accès (noms indicatifs) :
  - `GET /api/objets` — objets consultables et leurs critères de recherche ;
  - `GET /api/{objet}/recherche?…` — **recherche** paginée (exigence AO) ;
  - `GET /api/{objet}/{id}` — fiche (valeurs décodées + métadonnées d'affichage) ;
  - `GET /api/{objet}/{id}/relations` — objets liés **dans les deux sens** (parents et enfants), avec compteurs ;
  - `GET /api/{objet}/{id}/apercu` — version réduite pour le pré-affichage au survol ;
  - `GET /api/{objet}/{id}/chronologie` — événements datés ;
  - `DELETE /api/{objet}/{id}` — **suppression logique** (exigence AO) : enregistrée dans la base moteur, l'élément est ensuite exclu de toutes les lectures ; la base cliente n'est pas modifiée **[proposition]**. Réservée à un rôle **administrateur** (pas au gestionnaire), **réversible**, tracée (qui, quand, motif) ; elle masque aussi les éléments **composés** de l'objet, jamais ceux qui ne sont que référencés **[proposition]**.
- L'API est **versionnée** (`/api/v1`) et documentée en **OpenAPI**, pour pouvoir être appelée par d'autres systèmes du client que le portail (l'AO parle d'un « produit équipé d'API ») ; les appels de machine à machine passent par une authentification dédiée **[proposition]**.
- Performance (cible 2 s) : pagination systématique, sélection des seules colonnes utiles, chargement paresseux des relations, cache du métamodèle, et **rapport d'index manquants** sur les colonnes de recherche et de jointure à transmettre au DBA du client (l'outil ne crée pas d'index lui-même) **[proposition]**.

### 5.4 Portail (React 19)

Conçu pour un utilisateur occasionnel :
- **Accueil = recherche simple et tolérante** (nom partiel, date de naissance, numéro de contrat…), y compris **par bénéficiaire**, puisque notaires et bénéficiaires n'arrivent pas avec la même information. L'écran de recherche est **généré** depuis les critères du métamodèle (l'ESF le prévoyait développé à la main ; ici il devient générique) **[proposition]**.
- **Fiche synthétique** : l'essentiel sur un écran, détail à la demande ; libellés métier et valeurs décodées.
- **Liens** : survol → aperçu de l'objet lié ; clic → navigation (comportement décrit dans l'ESF).
- **Objets liés** listés par type, dans les deux sens.
- **Fil d'Ariane** permanent pour ne jamais se perdre.
- **Vue chronologique** de la vie d'un contrat (souscription, versements, avenants, changements de bénéficiaires, terme / décès).
- Consultation seule pour le gestionnaire.
- Composants livrés comme **paquet npm** du moteur ; le projet client fournit la charte graphique.

```
┌─────────────────────────────────────────────────────────────┐
│ Accueil › Personne DUPONT Jean › Contrat 123456              │
├─────────────────────────────────────────────────────────────┤
│ Contrat 123456 — Épargne retraite         Statut : Terminé  │
│ Date d'effet : 01/03/1998   Date de terme : 01/03/2018      │
│ Assuré : DUPONT Jean (survol = aperçu, clic = fiche)        │
├──────────────┬──────────────┬───────────────┬───────────────┤
│ Bénéficiaires│ Versements   │ Avenants      │ Chronologie   │
│ (3)          │ (142)        │ (4)           │               │
└──────────────┴──────────────┴───────────────┴───────────────┘
```

### 5.5 Purge RGPD et traçabilité

- **Règles de conservation paramétrables** par objet central : colonne de date de référence + durée + condition (ex. « personne décédée depuis plus de N ans »). Les vraies règles MacifVie sont à fournir ; le POC fonctionne avec une règle d'exemple **[proposition]**.
- **La purge passe par un script DBA** **[décidé]** : l'outil n'exécute jamais de suppression dans la base cliente.
- **Traitement planifié** : sélection des éléments éligibles → constitution d'un **lot de purge** (liste des éléments, en suivant uniquement les liens de composition) → génération d'un **script SQL Oracle** de suppression (enfants d'abord) remis au DBA **[proposition]**.
- Dès la constitution du lot, ses éléments sont **masqués** dans le portail (comme une suppression logique) **[proposition]**.
- Après exécution par le DBA, le lot est **confirmé** : en mode connecté, l'outil vérifie lui-même que les éléments ont disparu ; sinon un administrateur marque le lot comme exécuté **[proposition]**.
- **Journal des purges** dans la base moteur : objet, identifiant, règle appliquée, date. Ne contient pas les données personnelles purgées. Restitué par l'API et un écran → « liste des éléments purgés » (exigence AO).
- **Journal des consultations** (qui a consulté quoi, quand), vu la sensibilité des données **[proposition]**.

### 5.6 Projet client (livrable MacifVie)

- Une application Spring Boot et une application React qui dépendent du moteur (artefact Maven + paquet npm, sous licence).
- Contient : configuration de connexion, **paramétrage MacifVie** (métamodèle enrichi exporté), charte graphique, éventuelles extensions.
- C'est ce code source qui est remis à MacifVie. **L'acceptation de ce mode de livraison par MacifVie est à valider contractuellement.**

### 5.7 Démonstrations du POC

- **MacifVie** : portail sur un échantillon de leurs données, ou à défaut sur une **base synthétique** imitant un historique assurance-vie (personnes, contrats, bénéficiaires, versements, avenants), avec volontairement des conventions mélangées (vraies clés étrangères, liens `%_R_`, noms cryptiques) et un volume suffisant pour valider les 2 s **[proposition]**.
- **Futurs clients** : branchement en direct sur une **seconde base que l'outil n'a jamais vue** (ex. une base d'exemple publique PostgreSQL) pour montrer l'adaptation automatique **[proposition]**. Critère de réussite : un portail **navigable sans aucune correction** dès la première introspection, puis rendu **lisible en quelques minutes** de paramétrage (libellés, objet central). Cela fixe l'effort sur les règles de détection et justifie de garder l'écran d'administration pour plus tard **[proposition]**.

## 6. Lotissement proposé [proposition]

1. **Socle moteur** : lecture de scripts DDL Oracle, introspection (PostgreSQL de démonstration), génération de données fictives, détection (FK déclarées + `%_R_`), métamodèle, API fiche/relations, composants fiche + navigation + fil d'Ariane, base synthétique.
2. **Recherche & qualité d'affichage** : recherche générée, listes de valeurs/libellés, aperçu au survol, chronologie, suppression logique, mesures de performance.
3. **Conformité** : règles de purge, traitement planifié, journal des purges, journal des consultations.
4. **Packaging** : mode connecté sur Oracle, séparation moteur / projet client, projet client MacifVie, démonstration sur une seconde base, dossier de conception.

## 7. Laissé au constructeur

Organisation des modules, bibliothèque SQL exacte, outil de build front, format précis du fichier de paramétrage, stratégie de tests, design visuel détaillé.

## 8. Points ouverts (côté porteur / MacifVie)

- Recensement des données MacifVie et accès à un échantillon.
- Signification de « Zetyp ».
- Règles RGPD de conservation et de purge (durées, critères ; le mécanisme par script DBA est décidé).
- Confirmation par MacifVie que PostgreSQL sert de base moteur, leurs historiques restant sous Oracle.
- Échéance du POC, contenu attendu à cette date, taille de l'équipe.
- Volumétrie.
- Authentification / habilitations attendues.
- Acceptation contractuelle du mode de livraison (moteur sous licence + projet client).
