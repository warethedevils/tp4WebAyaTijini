# Utilisation de l'IA (TP 4 - Application Web)

## Assistant utilisé

**Claude** (Anthropic), dans l'application de bureau « Claude Code ». L'assistant travaille directement sur mes
fichiers : il lit, écrit et exécute du code et des commandes, avec mon compte Git et mon compte GitHub.

## Ce que l'assistant IA a fait

- Il a copié le code de mon application Web du TP 2 dans ce projet (changement du nom de package) et mis à jour
  les dépendances.
- Il a écrit le code du RAG : `MagasinsEmbeddings`, `QueryRouterAvecOuSansRag` et les modifications de `LlmClient`
  (routage, transformation de la question), ainsi que le `README.md`.
- Il a vérifié le fonctionnement de `LlmClient` (routage, transformation de la question, pas de RAG, streaming)
  avec un petit programme de test qui n'est pas dans le dépôt, avec ma clé de l'API de Gemini.
- Il a créé le dépôt GitHub et fait les commits et les pushs.

## Les commits

Les commits ont été faits par l'assistant au fur et à mesure du travail, un commit par étape (création du projet,
reprise du TP 2, puis une fonctionnalité du RAG par commit). Les dates des commits sont les dates réelles.
Les messages se terminent par la mention `Co-Authored-By: Claude`.

## Ce que j'ai fait moi-même

J'ai donné les consignes à l'assistant, fourni la clé de l'API, choisi les fonctionnalités, relu le code et les
résultats, et décidé de ce qui est envoyé au professeur.
