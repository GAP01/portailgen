<div align="center">

# 🧭 portailgen

**Donnez à n'importe quelle base historique un portail de consultation, sans écrire un seul écran.**

Portailgen lit le modèle de données d'une base (scripts SQL de création de tables), comprend comment les tables sont reliées, et génère un portail web de navigation rapide et intuitif.

![Java](https://img.shields.io/badge/Java-21-orange?logo=openjdk)
![Spring Boot](https://img.shields.io/badge/Spring_Boot-4-6DB33F?logo=springboot)
![React](https://img.shields.io/badge/React-19-61DAFB?logo=react)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16-4169E1?logo=postgresql)
![Statut](https://img.shields.io/badge/statut-POC_%C2%B7_lot_3-yellow)

</div>

---

## Le problème

Toutes les entreprises conservent des données « mortes » : contrats arrivés à terme, clients décédés, dossiers clos. Ces bases d'historique sont rarement consultées, mais le jour où un notaire ou un bénéficiaire pose une question, il faut **retrouver vite et sûrement** toute l'information.

Développer des écrans sur mesure pour des dizaines de tables consultées une fois par mois coûte cher et vieillit mal. Portailgen part du principe inverse : **le modèle de données suffit**.

## Comment ça marche

```mermaid
flowchart LR
    A["📄 Scripts SQL<br/>CREATE TABLE (Oracle)"] --> B["🔍 analyse"]
    O["✏️ overrides.json<br/>corrections manuelles"] --> B
    B --> M["🧩 metamodel.json"]
    M --> API["⚙️ API REST<br/>lecture seule"]
    DB[("🗄️ Base historique")] --> API
    API --> UI["🖥️ Portail React"]
```

1. **Analyse** — l'outil lit un export DDL Oracle, même « sale » (clauses de stockage, `GRANT`, séparateurs `/`…), sans aucune connexion à la base ni aucune donnée.
2. **Détection** — il retrouve les liens entre tables : clés étrangères déclarées, mais aussi liens implicites par convention de nommage (`ASSURE_R_PERSONNE` → `PERSONNE`). Il distingue les **compositions** (le versement fait partie du contrat) des simples **références**, et désigne l'**objet central**.
3. **Ajustement** — un fichier `overrides.json` versionné permet de corriger libellés, liens ou objet central. Une nouvelle analyse ne l'écrase jamais.
4. **Navigation** — le portail propose une recherche sur toutes les tables (casse et accents ignorés, ouverture directe sur un numéro exact), des listes en tableaux, une fiche « dossier » qui rassemble les objets liés, et un fil d'Ariane, pour toute table du modèle.

## Ce que voit le gestionnaire

| Accueil : recherche et tuiles | Fiche « dossier » |
|---|---|
| ![Accueil](docs/superpowers/plans/lot2-captures/01-accueil.png) | ![Fiche](docs/superpowers/plans/lot2-captures/06-fiche-personne-decedee.png) |

Autres écrans (résultats de recherche, listes, vue complète, 404) : [`docs/superpowers/plans/lot2-captures/`](docs/superpowers/plans/lot2-captures/).

## Points forts

| | |
|---|---|
| 🧠 **Générique** | Aucun code spécifique au client : un nouveau schéma = une nouvelle analyse. |
| 🔒 **Sûr** | Lecture seule ; identifiants SQL issus du seul métamodèle et quotés, valeurs toujours en paramètres liés. |
| ⚡ **Rapide** | Pagination systématique ; sur 10 000 personnes, moins de 60 ms par page et environ 1 s pour une recherche sur toutes les tables (objectif : < 2 s). |
| 🧩 **Robuste** | Clés composites, tables sans clé primaire, auto-références, identifiants d'URL opaques. |
| 🇫🇷 **Lisible** | Libellés métier : correction manuelle > commentaire de colonne > nom humanisé. |

## Architecture

```
engine/                     le moteur, réutilisable
├── engine-core             lecture DDL, détection des liens, métamodèle, données de démo
├── engine-api              API REST /api/v1 (Spring Boot, lecture seule)
├── engine-cli              portail-cli.jar : commandes `analyse`, `seed` et `index-script`
├── engine-atelier          atelier d'intégration (API :8090, lot 4)
├── engine-atelier-ui       console de l'atelier
└── engine-ui               composants React et thème CSS (@portailgen/engine-ui)

clients/demo/               un projet client : uniquement de la configuration (DDL Oracle)
├── ddl/                    schéma d'exemple (historique assurance vie)
├── overrides.json          corrections manuelles
├── backend/  frontend/     câblage Spring Boot et Vite
└── docker-compose.yml      PostgreSQL de démonstration

clients/sioucs/             un second projet client, généré depuis le MCD NatStar de SIOUCS
```

Le moteur et le projet client sont séparés : livrer un nouveau portail revient à fournir un DDL, un `overrides.json` et quelques lignes de câblage.

## Démarrage rapide

**Prérequis :** Java 21, Node.js 20+, Docker.

```bash
# 1. Base de démonstration
docker compose -f clients/demo/docker-compose.yml up -d

# 2. Construire le moteur
./mvnw -pl engine/engine-api,engine/engine-cli -am install -DskipTests

# 3. Analyser le schéma et générer 10 000 personnes fictives
java -jar engine/engine-cli/target/portail-cli.jar analyse \
     --ddl clients/demo/ddl/historique_assurance_vie.sql \
     --overrides clients/demo/overrides.json --out clients/demo/metamodel.json
java -jar engine/engine-cli/target/portail-cli.jar seed \
     --metamodel clients/demo/metamodel.json \
     --jdbc-url jdbc:postgresql://localhost:5433/demo --user demo --password demo --rows 10000

# 4. Lancer l'API puis le portail
./mvnw -pl clients/demo/backend spring-boot:run      # http://localhost:8080
npm install && npm run dev -w clients/demo/frontend  # http://localhost:5173
```

## Générer un portail depuis un MCD NatStar

Troisième source d'analyse, après le DDL Oracle et le schéma PostgreSQL connecté : l'export JSON du modèle objet NatStar (une entrée par classe, un attribut par colonne). Le lecteur ne connaît que ce format ; tout ce qui est propre au client va dans son `overrides.json`.

- **Types** déduits du nom de colonne : trigramme retiré (`PER_VNOM` → `VNOM`), puis la lettre de type (`V`/`C` texte, `D` date, `I`/`E` entier, `F` décimal) ; autre lettre → texte, signalé.
- **Clés et liens** : l'entrée `PRIMARY` donne la clé primaire, chaque `REFTO` une clé étrangère ; les `SETOF` et attributs `memory` sont ignorés ; une classe héritée (`inherit`) reprend la clé de son parent.
- **Raccourcis** (`shortcuts` dans `overrides.json`) : une fiche Personne affiche directement ses « Souscriptions » à travers la table de rôles intermédiaire.
- **Données de démonstration crédibles** : indications `fake` (nom, prénom, ville, IBAN, montant, date de fin…) et réglages `seed` (parent principal, minimum par parent) par table.

Le projet [`clients/sioucs/`](clients/sioucs/) en est l'exemple (le MCD source n'est pas versionné) :

```bash
docker compose -f clients/sioucs/docker-compose.yml up -d          # PostgreSQL sur 5434
java -jar engine/engine-cli/target/portail-cli.jar analyse --mcd "Doc de travail/MCD_SIOUCS_mini.json" \
     --overrides clients/sioucs/overrides.json --out clients/sioucs/metamodel.json
java -jar engine/engine-cli/target/portail-cli.jar seed --metamodel clients/sioucs/metamodel.json \
     --jdbc-url jdbc:postgresql://localhost:5434/sioucs --user sioucs --password sioucs --rows 10000
./mvnw -pl clients/sioucs/backend spring-boot:run                  # http://localhost:8081
npm run dev -w clients/sioucs/frontend                             # http://localhost:5174
```

| Fiche Personne : ses souscriptions en tête | Fiche Souscription : personnes et émissions |
|---|---|
| ![Personne](docs/superpowers/plans/lot3-captures/03-fiche-personne.png) | ![Souscription](docs/superpowers/plans/lot3-captures/04-fiche-souscription.png) |

Scénario complet (recherche par nom ou par numéro, émissions, mouvements techniques) : [`docs/superpowers/plans/lot3-captures/`](docs/superpowers/plans/lot3-captures/). Données entièrement fictives.

## Atelier d'intégration

Console web (lot 4) pour préparer le portail d'un client sans éditer de JSON à la main : analyse de la source, points d'entrée, libellés, champs masqués, tables de codes, colonnes d'ouverture, visibles aussitôt dans le portail en mode édition. Les corrections sont écrites dans l'`overrides.json` du projet ; le portail livré n'affiche aucune commande d'édition. L'API de l'atelier n'a pas d'authentification : elle n'écoute que sur 127.0.0.1.

```bash
./mvnw -pl engine/engine-atelier -am install -DskipTests
./mvnw -pl engine/engine-atelier spring-boot:run     # API :8090, projet clients/sioucs (--atelier.projet=... pour un autre)
npm run dev -w engine/engine-atelier-ui              # http://localhost:5190/#/atelier
```

**Import CSV de libellés** : en-têtes `table;colonne;libellé[;code]`. Sans `code`, la ligne renomme la colonne ; avec `code`, elle ajoute une entrée à la table de codes de la colonne.

```csv
table;colonne;libellé;code
PEPERSON;PER_CFAMVIE;Situation familiale;
PEPERSON;PER_CFAMVIE;Marié(e);M
```

## Personnaliser le thème

Le frontend importe la feuille de style du moteur, puis peut surcharger les variables `--pg-*` déclarées sur `.pg-app` :

```tsx
import { PortailApp } from '@portailgen/engine-ui';
import '@portailgen/engine-ui/styles.css';
import './theme.css'; // surcharges du client

<PortailApp apiBaseUrl="/api/v1" title="Historique assurance vie" logoUrl="/logo.svg" />
```

```css
/* theme.css */
.pg-app {
  --pg-primary: #0057b8;         /* accent : bordures, bouton de page courante */
  --pg-primary-strong: #003f87;  /* liens, boutons */
  --pg-header-bg: #1b1b3a;       /* bandeau d'en-tête, titres */
}
```

| Variable | Rôle |
|---|---|
| `--pg-primary`, `--pg-primary-strong`, `--pg-primary-soft` | couleur d'accent, version foncée (liens, boutons), version claire (survol des lignes) |
| `--pg-header-bg` | fond de l'en-tête et couleur des titres |
| `--pg-bg`, `--pg-surface` | fond de page, fond des cartes et tableaux |
| `--pg-text`, `--pg-muted`, `--pg-border` | texte, texte secondaire, bordures |
| `--pg-danger`, `--pg-danger-soft` | pastille d'état (ex. « Décédé le… ») et messages d'erreur |
| `--pg-radius`, `--pg-font` | arrondi des cartes, police |

Les libellés, colonnes des tableaux, colonnes de recherche et pastille d'état se règlent dans `overrides.json` (voir [CLAUDE.md](CLAUDE.md)).

## Tests

```bash
./mvnw verify                  # tests Java (Testcontainers : Docker requis)
npm test -w engine/engine-ui   # tests des composants React (Vitest)
npm test -w engine/engine-atelier-ui  # tests de la console de l'atelier
```

## Feuille de route

- [x] **Lot 1 — socle moteur** : analyse DDL, détection des liens, API de lecture, composants React, démo
- [x] **Lot 2 — ergonomie et recherche** : thème, accueil recherche + tuiles, recherche multi-tables, listes en tableaux, fiche « dossier »
- [x] **Lot 3 — MCD NatStar** : `analyse --mcd`, raccourcis à travers une table intermédiaire, données de démo crédibles, projet `clients/sioucs`
- [ ] Listes de valeurs
- [ ] Aperçu au survol et vue chronologique
- [x] Script des index recommandés pour les gros volumes (`index-script`, à remettre au DBA)
- [ ] Suppression logique et purge RGPD (via script DBA)
- [ ] Journalisation des consultations et authentification
- [ ] Analyse connectée directement à Oracle

## Documentation

- [Conception](docs/superpowers/specs/2026-11-17-generateur-portail-historique-design.md)
- [Plan du lot 1](docs/superpowers/plans/2026-11-17-lot1-socle-moteur.md)
- [Conception du lot 2](docs/superpowers/specs/2026-11-27-lot2-ergonomie-recherche-design.md) · [Plan du lot 2](docs/superpowers/plans/2026-11-27-lot2-ergonomie-recherche.md)
- [Conception du lot 3](docs/superpowers/specs/2026-12-01-lot3-mcd-sioucs-design.md) · [Plan du lot 3](docs/superpowers/plans/2026-12-01-lot3-mcd-sioucs.md)
- [CLAUDE.md](CLAUDE.md) — commandes détaillées et règles d'architecture

---

<div align="center"><sub>Premier cas d'application : portail trentenaire d'historique assurance vie.</sub></div>
