package ma.emsi.ayatijini.tp4.llm;

import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.memory.ChatMemory;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.google.genai.GoogleGenAiChatModel;
import dev.langchain4j.model.google.genai.GoogleGenAiStreamingChatModel;
import dev.langchain4j.rag.DefaultRetrievalAugmentor;
import dev.langchain4j.rag.RetrievalAugmentor;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.rag.content.retriever.EmbeddingStoreContentRetriever;
import dev.langchain4j.rag.query.router.LanguageModelQueryRouter;
import dev.langchain4j.rag.query.router.QueryRouter;
import dev.langchain4j.rag.query.transformer.CompressingQueryTransformer;
import dev.langchain4j.rag.query.transformer.QueryTransformer;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.service.TokenStream;
import dev.langchain4j.store.embedding.EmbeddingStore;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.Dependent;
import jakarta.inject.Inject;

import java.io.Serializable;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Classe "métier" liée au LLM choisi (Gemini) : elle s'appuie sur LangChain4j pour envoyer les questions
 * de l'utilisateur à l'API du LLM et pour conserver l'historique de la conversation.
 * Les réponses du LLM sont reçues en streaming, au fur et à mesure de leur génération.
 * <p>
 * La portée Dependent fait que l'instance injectée dans le backing bean est supprimée en même temps que lui.
 * La classe implémente Serializable car le backing bean (de portée view) l'est, et donc toutes les classes
 * des instances qu'il contient doivent l'être.
 */
@Dependent
public class LlmClient implements Serializable {

    /**
     * Nom de la variable d'environnement qui contient la clé secrète de l'API de Gemini.
     * La clé n'est jamais écrite dans le code.
     */
    private static final String NOM_VARIABLE_CLE = "GEMINI_KEY";

    private static final String NOM_MODELE = "gemini-3.5-flash-lite";

    /**
     * Le rôle système que l'utilisateur a choisi pour l'assistant IA.
     */
    private String systemRole;

    /**
     * Interface du service IA ; son implémentation est fournie par LangChain4j.
     */
    private Assistant assistant;

    /**
     * Mémoire de la conversation. L'API des LLM est sans état : c'est le client qui doit garder
     * l'historique de la conversation (tous les messages échangés depuis le début).
     * LangChain4j envoie cet historique avec chaque nouvelle question, et il ajoute lui-même à la mémoire
     * la question et la réponse quand le LLM a fini de répondre.
     */
    private ChatMemory chatMemory;

    /**
     * Accumule le nombre de tokens utilisés pendant la session (même instance pour toute la session).
     */
    @Inject
    private CompteurTokens compteurTokens;

    /**
     * Total des tokens de la session, récupéré dans le thread de la requête HTTP au moment de l'envoi d'une question.
     * Il sera utilisé dans l'autre thread qui reçoit la fin de la réponse du LLM (voir CompteurTokens).
     */
    private transient AtomicLong totalTokensSession;

    /**
     * Magasins d'embeddings des documents utilisés pour le RAG (ingestion faite une fois pour l'application).
     */
    @Inject
    private MagasinsEmbeddings magasinsEmbeddings;

    /**
     * Crée le modèle qui représente le LLM, la mémoire de la conversation et l'assistant, avec le RAG.
     * Ce code n'est pas dans le constructeur car il utilise le bean injecté magasinsEmbeddings,
     * qui n'est pas encore injecté pendant l'exécution du constructeur.
     */
    @PostConstruct
    void init() {
        // Récupère la clé secrète du LLM dans la variable d'environnement
        String llmKey = System.getenv(NOM_VARIABLE_CLE);
        if (llmKey == null || llmKey.isBlank()) {
            throw new IllegalStateException("La variable d'environnement " + NOM_VARIABLE_CLE
                    + " (clé de l'API de Gemini) n'est pas définie.");
        }

        // Le modèle qui représente le LLM, en version "streaming" (création avec le pattern "builder")
        StreamingChatModel model = GoogleGenAiStreamingChatModel.builder()
                .apiKey(llmKey)
                .modelName(NOM_MODELE)
                .logRequestsAndResponses(true)
                .build();

        // Modèle "ordinaire" (sans streaming) pour les décisions prises pendant le RAG (routage) :
        // ces réponses courtes ne sont pas affichées à l'utilisateur.
        ChatModel modelRag = GoogleGenAiChatModel.builder()
                .apiKey(llmKey)
                .modelName(NOM_MODELE)
                .temperature(0.0)
                .timeout(Duration.ofSeconds(60))
                .logRequestsAndResponses(true)
                .build();

        // Création de l'assistant, avec une mémoire qui garde jusqu'à 20 messages
        this.chatMemory = MessageWindowChatMemory.withMaxMessages(20);
        this.assistant = AiServices.builder(Assistant.class)
                .streamingChatModel(model)
                .chatMemory(chatMemory)
                .retrievalAugmentor(creerRetrievalAugmentor(modelRag))
                .build();
    }

    /**
     * Phase 2 du RAG : la question est d'abord transformée en tenant compte de la conversation ; ensuite,
     * avec un ContentRetriever par document, le LM choisit dans quel(s) document(s) chercher les informations
     * pour répondre à la question (routage).
     */
    private RetrievalAugmentor creerRetrievalAugmentor(ChatModel modelRag) {
        ContentRetriever retrieverCours = creerContentRetriever(magasinsEmbeddings.getMagasinCours());
        ContentRetriever retrieverCuisine = creerContentRetriever(magasinsEmbeddings.getMagasinCuisine());

        Map<ContentRetriever, String> descriptions = new HashMap<>();
        descriptions.put(retrieverCours,
                "Support de cours sur l'intelligence artificielle : fine-tuning des modèles de langage, "
                + "RAG (Retrieval-Augmented Generation), embeddings et LangChain4j");
        descriptions.put(retrieverCuisine,
                "Document sur la cuisine marocaine : plats traditionnels (tajine, couscous, harira, pastilla), "
                + "thé à la menthe, épices, pâtisseries et traditions des repas");
        QueryRouter routageDocuments = new LanguageModelQueryRouter(modelRag, descriptions);
        // Pas de RAG du tout si la question ne porte sur aucun des 2 documents (par exemple "Bonjour")
        QueryRouter queryRouter = new QueryRouterAvecOuSansRag(modelRag,
                "l'intelligence artificielle (RAG, fine-tuning, embeddings, LangChain4j) ou la cuisine marocaine",
                routageDocuments);

        // Avant le routage et la recherche, la question est réécrite par le LM en tenant compte de l'historique
        // de la conversation ("à quoi c'est comparé ?" devient une question qui a un sens toute seule).
        QueryTransformer queryTransformer = new CompressingQueryTransformer(modelRag);

        return DefaultRetrievalAugmentor.builder()
                .queryTransformer(queryTransformer)
                .queryRouter(queryRouter)
                .build();
    }

    private ContentRetriever creerContentRetriever(EmbeddingStore<TextSegment> magasin) {
        return EmbeddingStoreContentRetriever.builder()
                .embeddingStore(magasin)
                .embeddingModel(magasinsEmbeddings.getEmbeddingModel())
                .maxResults(2)
                .minScore(0.5)
                .build();
    }

    /**
     * Définit le rôle système. Le contexte change complètement avec un nouveau rôle : la mémoire est donc vidée
     * avant d'y ajouter le rôle, sous la forme d'un SystemMessage pour que le LLM en tienne compte.
     *
     * @param systemRole le rôle système choisi par l'utilisateur.
     */
    public void setSystemRole(String systemRole) {
        this.systemRole = systemRole;
        this.chatMemory.clear();
        this.chatMemory.add(SystemMessage.from(systemRole));
    }

    /**
     * Retourne le rôle système en cours.
     *
     * @return le rôle système.
     */
    public String getSystemRole() {
        return systemRole;
    }

    /**
     * Envoie une requête (la question de l'utilisateur) au LLM. La requête n'est pas encore envoyée :
     * l'appelant doit configurer le TokenStream retourné (actions à effectuer pour chaque réponse partielle,
     * à la fin de la réponse et en cas d'erreur), puis appeler sa méthode start().
     * L'historique de la conversation est ajouté à la requête par LangChain4j.
     *
     * @param question la question de l'utilisateur.
     * @return le flux des réponses partielles du LLM.
     */
    public TokenStream envoyerRequete(String question) {
        // Cette méthode est appelée dans le thread de la requête HTTP, où le contexte de la session est actif :
        // c'est le moment de récupérer l'objet qui accumule les tokens de la session.
        this.totalTokensSession = compteurTokens.getAccumulateur();
        return assistant.chat(question);
    }

    /**
     * Retourne le nombre total de tokens utilisés depuis le début de la session.
     * Peut être appelée dans l'autre thread, celui qui reçoit la fin de la réponse du LLM.
     *
     * @return le total des tokens de la session.
     */
    public long getTotalTokens() {
        return totalTokensSession == null ? 0 : totalTokensSession.get();
    }

    /**
     * À appeler quand le LLM a fini de répondre : ajoute les tokens utilisés par la requête au total de la session.
     * Cette méthode est appelée dans un autre thread que celui de la requête HTTP.
     * <p>
     * La mémoire de la conversation n'a pas besoin d'être mise à jour : LangChain4j y ajoute la réponse du LLM
     * tout seul quand la réponse est terminée.
     *
     * @param reponse la réponse complète du LLM, avec les nombres de tokens utilisés.
     */
    public void addReponse(ChatResponse reponse) {
        Integer tokens = reponse.tokenUsage() == null ? null : reponse.tokenUsage().totalTokenCount();
        if (tokens != null && totalTokensSession != null) {
            totalTokensSession.addAndGet(tokens);
        }
    }
}
