# TP 4 - Application Web de chat avec RAG (Aya Tijini)

Reprise de l'application Web du TP 2 (Jakarta EE 11, JSF, PrimeFaces, LangChain4j et Gemini, réponses en
streaming avec un websocket), à laquelle est ajouté du **RAG sur 2 fichiers PDF**.

Les tests qui ont préparé cette application sont dans le dépôt `tp4TestsAyaTijini`.

## Fonctionnalités du RAG

| Fonctionnalité (test de l'énoncé) | Où dans le code |
|---|---|
| RAG sur 2 PDF : support de cours « Fine-tuning et RAG » et document sur la cuisine marocaine | `MagasinsEmbeddings` (ingestion) |
| **Transformation de la question** (test 2) : `CompressingQueryTransformer` | `LlmClient.creerRetrievalAugmentor` |
| **Routage** (test 3) : `LanguageModelQueryRouter`, le LM choisit le document où chercher | `LlmClient.creerRetrievalAugmentor` |
| **Pas de RAG** (test 4) : si la question ne porte sur aucun des documents (« Bonjour »), aucun extrait n'est ajouté | `QueryRouterAvecOuSansRag` |

Pour chaque question, dans l'ordre : la question est réécrite avec l'historique de la conversation, le LM dit s'il
faut faire du RAG, puis il choisit le (ou les) document(s) ; les 2 segments les plus proches de la question (score
au moins 0,5) sont ajoutés au prompt, et la réponse est envoyée à la page au fur et à mesure.

## Organisation du code

| Fichier | Rôle |
|---|---|
| `src/main/webapp/index.xhtml` | Page JSF du TP 2 : rôle système, question, réponse et conversation |
| `.../tp4/jsf/Bb.java` | Backing bean (`@ViewScoped`) du TP 2 |
| `.../tp4/llm/LlmClient.java` | Crée les modèles Gemini (streaming pour la réponse, sans streaming pour les décisions du RAG), la mémoire et l'assistant avec son `RetrievalAugmentor` |
| `.../tp4/llm/MagasinsEmbeddings.java` | Bean `@ApplicationScoped` : phase 1 du RAG (Tika, découpage, embeddings AllMiniLmL6V2, un `InMemoryEmbeddingStore` par document), faite une fois au démarrage de l'application |
| `.../tp4/llm/QueryRouterAvecOuSansRag.java` | `QueryRouter` qui demande au LM (avec un `PromptTemplate`) s'il faut faire du RAG avant de déléguer le routage |
| `.../tp4/llm/Assistant.java`, `CompteurTokens.java` | Service IA (`TokenStream`) et compteur de tokens de la session, du TP 2 |

## Lancer l'application

1. Clé de l'API de Gemini dans la variable d'environnement **`GEMINI_KEY`** (redémarrer Payara ou l'IDE ensuite).
2. Copier le support de cours `rag.pdf` (**non versionné**,
   http://richard.grin.free.fr/emsi/casablanca-ia/supports/rag.pdf) dans `src/main/resources`.
3. `mvn clean package`, puis déployer `target/tp4WebAyaTijini-1.0-SNAPSHOT.war` sur Payara 7.
4. Ouvrir http://localhost:8080/tp4WebAyaTijini-1.0-SNAPSHOT/

Les requêtes envoyées à Gemini (et donc ce que le RAG ajoute à la question) sont écrites dans le log de Payara
(`logRequestsAndResponses(true)`, dépendance `slf4j-jdk14`).

Sous Windows, si Java refuse le certificat de l'API de Gemini (« PKIX path building failed »), ajouter l'option JVM
`-Djavax.net.ssl.trustStoreType=WINDOWS-ROOT` au serveur d'application.

## Versions

| Élément | Version |
|---|---|
| Java | 25 |
| Jakarta EE (Web Profile) | 11 |
| PrimeFaces | 16.0.1 |
| LangChain4j (BOM) | 1.24.1 |
| Modèle Gemini | `gemini-3.5-flash-lite` |
