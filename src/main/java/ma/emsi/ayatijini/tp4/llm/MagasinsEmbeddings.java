package ma.emsi.ayatijini.tp4.llm;

import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.DocumentParser;
import dev.langchain4j.data.document.DocumentSplitter;
import dev.langchain4j.data.document.loader.ClassPathDocumentLoader;
import dev.langchain4j.data.document.parser.apache.tika.ApacheTikaDocumentParser;
import dev.langchain4j.data.document.splitter.DocumentSplitters;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.embedding.onnx.allminilml6v2.AllMiniLmL6V2EmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingStore;
import dev.langchain4j.store.embedding.inmemory.InMemoryEmbeddingStore;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.Initialized;
import jakarta.enterprise.event.Observes;

import java.util.List;
import java.util.logging.Logger;

/**
 * Phase 1 du RAG (ingestion), faite une seule fois pour toute l'application : chaque document PDF est découpé
 * en segments, dont les embeddings sont enregistrés dans un magasin d'embeddings en mémoire.
 * <p>
 * Un magasin par source de documents, pour que le routage puisse choisir où chercher :
 * le support de cours sur le RAG et un document sur la cuisine marocaine.
 */
@ApplicationScoped
public class MagasinsEmbeddings {

    private static final Logger LOGGER = Logger.getLogger(MagasinsEmbeddings.class.getName());

    /**
     * Modèle d'embeddings local : il tourne dans le serveur et ne consomme pas de tokens.
     */
    private EmbeddingModel embeddingModel;

    private EmbeddingStore<TextSegment> magasinCours;
    private EmbeddingStore<TextSegment> magasinCuisine;

    @PostConstruct
    void init() {
        embeddingModel = new AllMiniLmL6V2EmbeddingModel();
        magasinCours = ingerer("rag.pdf");
        magasinCuisine = ingerer("cuisine-marocaine.pdf");
    }

    /**
     * Force la création du bean (et donc l'ingestion des documents) au démarrage de l'application,
     * pour que la première question ne soit pas ralentie par l'ingestion.
     */
    void demarrage(@Observes @Initialized(ApplicationScoped.class) Object evenement) {
        LOGGER.info("Documents prêts pour le RAG");
    }

    private EmbeddingStore<TextSegment> ingerer(String nomFichier) {
        DocumentParser documentParser = new ApacheTikaDocumentParser();
        // Les PDF sont dans src/main/resources, donc dans WEB-INF/classes de l'application
        Document document = ClassPathDocumentLoader.loadDocument(nomFichier, documentParser,
                MagasinsEmbeddings.class.getClassLoader());

        DocumentSplitter splitter = DocumentSplitters.recursive(300, 30);
        List<TextSegment> segments = splitter.split(document);

        List<Embedding> embeddings = embeddingModel.embedAll(segments).content();
        EmbeddingStore<TextSegment> magasin = new InMemoryEmbeddingStore<>();
        magasin.addAll(embeddings, segments);
        LOGGER.info(() -> nomFichier + " : " + segments.size() + " segments enregistrés");
        return magasin;
    }

    public EmbeddingModel getEmbeddingModel() {
        return embeddingModel;
    }

    public EmbeddingStore<TextSegment> getMagasinCours() {
        return magasinCours;
    }

    public EmbeddingStore<TextSegment> getMagasinCuisine() {
        return magasinCuisine;
    }
}
