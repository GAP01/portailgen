# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## État du dépôt

Aucun code n'existe encore. Le dossier contient uniquement les deux documents de cadrage, qui font foi pour le besoin :

- `Appel d'offre.docx` : appel d'offres (périmètre, stack imposée, performance, livrables).
- `Portail trentenaire.docx` : ESF « FEV1889 – Portail trentenaire » (Mutavie). Seule la section *Solutions détaillées* est réellement renseignée ; le reste est un gabarit vide (lexique, volumétrie, chiffrage, lotissement…).

Ne pas inventer de commandes de build/test tant que le projet n'est pas initialisé ; mettre à jour ce fichier lorsqu'il le sera.

## Objectif

POC d'un **portail trentenaire** : stocker des données et les afficher dans un portail web destiné à un gestionnaire. Périmètre initial : **les adhérents**. Le code source sera remis à MacifVie, accompagné d'une présentation du dossier de conception.

## Stack imposée

Java 21 / Spring Boot / PostgreSQL / React 19.

## Exigences de l'appel d'offres

- Le portail affiche **toutes** les données enregistrées en base.
- Navigation simple et fluide pour le gestionnaire.
- **Purge RGPD autonome** : le produit purge lui-même les éléments quand la réglementation l'impose et **fournit la liste des éléments purgés**.
- API exposant :
  - un service de **recherche** d'une ressource selon des paramètres d'entrée ;
  - un service de **suppression logique** d'une ressource (pas de suppression physique).
- **Performance** : aucune page ne doit dépasser 2 secondes d'affichage.
- Recensement des données : « à définir » (aucun modèle de données fourni pour l'instant).

## Architecture cible (ESF – Solutions détaillées)

Le cœur du projet est un **moteur d'IHM générique piloté par le modèle de données (MCD)**, et non des écrans codés à la main.

- **Modèle en étoile** centré sur l'objet **Personne** ; toutes les autres tables en découlent.
- **Seul point d'entrée développé spécifiquement** : l'IHM de recherche de l'objet principal (à rendre dynamique autant que possible).
- Une fois l'objet principal consulté, **toutes les IHM sont générées dynamiquement** à la lecture des métadonnées et des données.
- Chaque colonne porte un **paramétrage stocké dans le MCD** ; le **libellé affiché** d'un champ vient d'une colonne de libellé ou de la description de la colonne (ex. `COMMENT ON COLUMN` PostgreSQL).
- Le rendu d'une donnée dépend du type de la colonne :
  - **énuméré** → afficher le libellé correspondant ;
  - **Zetyp** → afficher le libellé correspondant (terme métier non défini dans les documents : demander sa signification avant d'implémenter) ;
  - **clé étrangère** → au survol du bouton, pré-affichage de l'IHM cible ; au clic, navigation vers cette IHM.
- **Convention de détection des clés étrangères** : le nom de colonne suit le motif `%_R_NomTable` (le suffixe `_R_<NomTable>` désigne la table référencée). Cette convention conditionne tout le moteur de navigation ; la respecter dans tout schéma créé.
- La navigation doit fonctionner **dans les deux sens** (parent → enfants et enfant → parent). La phrase correspondante de l'ESF est tronquée : clarifier avec l'utilisateur le mécanisme attendu pour la navigation inverse.

## Points ouverts à clarifier plutôt qu'à supposer

- Signification de « Zetyp ».
- Liste des données/tables (recensement « à définir »).
- Règles RGPD de purge (durées de conservation, critères) — non précisées.
- Volumétrie attendue — non renseignée.
