package ma.emsi.ayatijini.tp4.llm;

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.input.Prompt;
import dev.langchain4j.model.input.PromptTemplate;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.rag.query.Query;
import dev.langchain4j.rag.query.router.QueryRouter;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;

/**
 * QueryRouter qui commence par demander au LM s'il faut faire du RAG.
 * <p>
 * Si la question ne porte sur aucun des sujets des documents (par exemple "Bonjour" ou "Merci"), aucun
 * ContentRetriever n'est retourné : il n'y a pas de RAG et aucun extrait de document n'est ajouté à la question.
 * Sinon, le choix des documents est délégué à un autre QueryRouter (le routage par le LM).
 */
public class QueryRouterAvecOuSansRag implements QueryRouter {

    private static final PromptTemplate TEMPLATE = PromptTemplate.from(
            "Est-ce que la requête '{{requete}}' porte sur un de ces sujets : {{sujets}} ? "
            + "Réponds seulement par 'oui', 'non', ou 'peut-être'.");

    private final ChatModel model;
    private final String sujets;
    private final QueryRouter routeur;

    /**
     * @param model  le LM qui décide s'il faut faire du RAG.
     * @param sujets les sujets des documents, en langage naturel.
     * @param routeur le QueryRouter utilisé quand il faut faire du RAG.
     */
    public QueryRouterAvecOuSansRag(ChatModel model, String sujets, QueryRouter routeur) {
        this.model = model;
        this.sujets = sujets;
        this.routeur = routeur;
    }

    @Override
    public Collection<ContentRetriever> route(Query query) {
        Prompt prompt = TEMPLATE.apply(Map.of("requete", query.text(), "sujets", sujets));
        String reponse = model.chat(prompt.text());
        if (reponse.toLowerCase().contains("non")) {
            // Pas de RAG
            return Collections.emptyList();
        }
        return routeur.route(query);
    }
}
