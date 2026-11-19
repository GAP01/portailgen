<div align="center">

# 🧭 portailgen

**Donnez à n'importe quelle base historique un portail de consultation, sans écrire un seul écran.**

Portailgen lit le modèle de données d'une base (scripts SQL de création de tables), comprend comment les tables sont reliées, et génère un portail web de navigation rapide et intuitif.

![Java](https://img.shields.io/badge/Java-21-orange?logo=openjdk)
![Spring Boot](https://img.shields.io/badge/Spring_Boot-4-6DB33F?logo=springboot)
![React](https://img.shields.io/badge/React-19-61DAFB?logo=react)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16-4169E1?logo=postgresql)
![Statut](https://img.shields.io/badge/statut-POC_%C2%B7_lot_1-yellow)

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
4. **Navigation** — le portail affiche listes, fiches, objets liés dans les deux sens et fil d'Ariane, pour toute table du modèle.

## Ce que voit le gestionnaire

```
 Personne › DUPONT Jean › Contrat C-2004-118
 ┌──────────────────────────────────────────────────────────────┐
 │ Contrat C-2004-118                                           │
 │  Assuré ........... DUPONT Jean  ↗                           │
 │  Date d'effet ..... 12/03/2004                               │
 │  Date de terme .... 12/03/2019                               │
 │  Épargne constituée (euros) ... 48 210,00                    │
 ├──────────────────────────────────────────────────────────────┤
 │ [ Bénéficiaires (2) ] [ Versements (37) ] [ Journal (5) ]    │
 └──────────────────────────────────────────────────────────────┘
```

## Points forts

| | |
|---|---|
| 🧠 **Générique** | Aucun code spécifique au client : un nouveau schéma = une nouvelle analyse. |
| 🔒 **Sûr** | Lecture seule ; identifiants SQL issus du seul métamodèle et quotés, valeurs toujours en paramètres liés. |
| ⚡ **Rapide** | Pagination systématique ; moins de 40 ms par requête mesurés sur 10 000 personnes (objectif : < 2 s). |
| 🧩 **Robuste** | Clés composites, tables sans clé primaire, auto-références, identifiants d'URL opaques. |
| 🇫🇷 **Lisible** | Libellés métier : correction manuelle > commentaire de colonne > nom humanisé. |

## Architecture

```
engine/                     le moteur, réutilisable
├── engine-core             lecture DDL, détection des liens, métamodèle, données de démo
├── engine-api              API REST /api/v1 (Spring Boot, lecture seule)
├── engine-cli              portail-cli.jar : commandes `analyse` et `seed`
└── engine-ui               composants React (@portailgen/engine-ui)

clients/demo/               un projet client : uniquement de la configuration
├── ddl/                    schéma d'exemple (historique assurance vie)
├── overrides.json          corrections manuelles
├── backend/  frontend/     câblage Spring Boot et Vite
└── docker-compose.yml      PostgreSQL de démonstration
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

## Tests

```bash
./mvnw verify                  # 100 tests Java (Testcontainers : Docker requis)
npm test -w engine/engine-ui   # tests des composants React (Vitest)
```

## Feuille de route

- [x] **Lot 1 — socle moteur** : analyse DDL, détection des liens, API de lecture, composants React, démo
- [ ] Recherche plein texte et listes de valeurs
- [ ] Aperçu au survol et vue chronologique
- [ ] Rapport des index manquants pour les gros volumes
- [ ] Suppression logique et purge RGPD (via script DBA)
- [ ] Journalisation des consultations et authentification
- [ ] Analyse connectée directement à Oracle

## Documentation

- [Conception](docs/superpowers/specs/2026-11-17-generateur-portail-historique-design.md)
- [Plan du lot 1](docs/superpowers/plans/2026-11-17-lot1-socle-moteur.md)
- [CLAUDE.md](CLAUDE.md) — commandes détaillées et règles d'architecture

---

<div align="center"><sub>Premier cas d'application : portail trentenaire d'historique assurance vie.</sub></div>
