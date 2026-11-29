package ma.emsi.ayatijini.tp4.jsf;


import dev.langchain4j.service.TokenStream;
import ma.emsi.ayatijini.tp4.llm.CompteurTokens;
import ma.emsi.ayatijini.tp4.llm.LlmClient;
import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.FacesContext;
import jakarta.faces.model.SelectItem;
import jakarta.faces.push.Push;
import jakarta.faces.push.PushContext;
import jakarta.faces.view.ViewScoped;
import jakarta.inject.Inject;
import jakarta.inject.Named;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Backing bean pour la page JSF index.xhtml.
 * Portée view pour conserver l'état de la conversation qui dure pendant plusieurs requêtes HTTP.
 * La portée view nécessite l'implémentation de Serializable (le backing bean peut être mis en mémoire secondaire).
 */
@Named
@ViewScoped
public class Bb implements Serializable {

    /**
     * Rôle "système" que l'on attribuera plus tard à un LLM.
     * Possible d'écrire un nouveau rôle dans la liste déroulante.
     */
    private String roleSysteme;

    /**
     * Quand le rôle est choisi par l'utilisateur dans la liste déroulante,
     * il n'est plus possible de le modifier (voir code de la page JSF), sauf si on veut un nouveau chat.
     */
    private boolean roleSystemeChangeable = true;

    /**
     * Liste de tous les rôles de l'API prédéfinis.
     */
    private List<SelectItem> listeRolesSysteme;

    /**
     * Dernière question posée par l'utilisateur.
     */
    private String question;
    /**
     * Dernière réponse de l'API OpenAI.
     */
    private String reponse;
    /**
     * La conversation depuis le début.
     */
    private StringBuilder conversation = new StringBuilder();

    /**
     * Client du LLM (Gemini, avec LangChain4j) : le backing bean lui délègue l'interface avec l'API du LLM.
     */
    @Inject
    private LlmClient llmClient;

    /**
     * Nombre de tokens utilisés depuis le début de la session (même instance pour tous les backing beans
     * de la session, et pour LlmClient qui y ajoute les tokens de chaque requête).
     */
    @Inject
    private CompteurTokens compteurTokens;

    /**
     * Websocket du channel "chat" (voir la balise f:websocket de la page) : permet d'envoyer à la page,
     * au fur et à mesure, les réponses partielles du LLM.
     */
    @Inject
    @Push(channel = "chat")
    private PushContext webSocketPourChat;

    /**
     * Contexte JSF. Utilisé pour qu'un message d'erreur s'affiche dans le formulaire.
     */
    @Inject
    private FacesContext facesContext;

    /**
     * Obligatoire pour un bean CDI (classe gérée par CDI), s'il y a un autre constructeur.
     */
    public Bb() {
    }

    public String getRoleSysteme() {
        return this.roleSysteme;
    }

    public void setRoleSysteme(String roleSysteme) {
        this.roleSysteme = roleSysteme;
    }

    public boolean isRoleSystemeChangeable() {
        return this.roleSystemeChangeable;
    }

    public String getQuestion() {
        return this.question;
    }

    public void setQuestion(String question) {
        this.question = question;
    }

    public String getReponse() {
        return this.reponse;
    }

    /**
     * setter indispensable pour le textarea.
     *
     * @param reponse la réponse à la question.
     */
    public void setReponse(String reponse) {
        this.reponse = reponse;
    }

    /**
     * Propriété en lecture seule : nombre de tokens utilisés depuis le début de la session, même après
     * un changement de rôle système (nouveau chat).
     *
     * @return le nombre total de tokens.
     */
    public long getNombreTokens() {
        return compteurTokens.getTotal();
    }

    public String getConversation() {
        return conversation.toString();
    }

    public void setConversation(String conversation) {
        this.conversation = new StringBuilder(conversation);
    }

    /**
     * Envoie la question au LLM par l'intermédiaire de llmClient et affiche sa réponse au fur et à mesure
     * de sa génération (streaming).
     * Le rôle système est transmis à llmClient au début de la conversation.
     * <p>
     * Cette méthode retourne tout de suite, sans attendre la réponse du LLM. Chaque réponse partielle est envoyée
     * à la page par le websocket, puis un dernier message envoyé à la fin de la réponse met à jour la conversation.
     *
     * @return null pour rester sur la même page.
     */
    public String envoyer() {
        if (this.question == null || this.question.isBlank()) {
            // Erreur ! Le formulaire va être réaffiché en réponse à la requête POST, avec un message d'erreur.
            FacesMessage message = new FacesMessage(FacesMessage.SEVERITY_ERROR,
                    "Texte question vide", "Il manque le texte de la question");
            facesContext.addMessage(null, message);
            return null;
        }

        if (this.conversation.isEmpty()) { // Si la conversation n'a pas encore commencé
            // Indique le rôle système à llmClient (la mémoire de la conversation y est vidée)
            this.llmClient.setSystemRole(this.roleSysteme);
            // Fige la liste déroulante qui permet de choisir le rôle système
            this.roleSystemeChangeable = false;
        }

        // La question est gardée ici car, quand la réponse sera terminée, l'utilisateur aura peut-être
        // déjà commencé à écrire une autre question.
        final String questionEnvoyee = this.question;

        // Envoie la question au LLM : le TokenStream est configuré avant d'être démarré.
        try {
            TokenStream tokenStream = this.llmClient.envoyerRequete(questionEnvoyee);
            tokenStream
                    // Pour chaque réponse partielle (un token ou, souvent, un groupe de tokens) : elle est envoyée
                    // dans le websocket, et la page l'ajoute à la zone de la réponse.
                    .onPartialResponse(tokens -> webSocketPourChat.send(tokens))
                    // Quand le LLM a fini de répondre : comptage des tokens, mise à jour de la conversation,
                    // puis envoi d'un message particulier qui indique à la page que la réponse est terminée.
                    .onCompleteResponse(response -> {
                        this.reponse = response.aiMessage().text();
                        this.llmClient.addReponse(response);
                        afficherConversation(questionEnvoyee);
                        webSocketPourChat.send(Map.of(
                                "conversation", this.conversation.toString(),
                                "tokens", this.llmClient.getTotalTokens()));
                    })
                    .onError(erreur -> webSocketPourChat.send(Map.of(
                            "erreur", "Problème avec l'API du LLM : " + erreur.getMessage())))
                    .start();
        } catch (Exception e) {
            // Problème avec l'API du LLM (clé incorrecte, quota dépassé, réseau...) : le message d'erreur
            // est affiché dans le formulaire.
            FacesMessage message = new FacesMessage(FacesMessage.SEVERITY_ERROR,
                    "Problème de connexion avec l'API du LLM",
                    "Problème de connexion avec l'API du LLM : " + e.getMessage());
            facesContext.addMessage(null, message);
        }

        return null;
    }

    /**
     * Pour un nouveau chat.
     * Termine la portée view en retournant "index" (la page index.xhtml sera affichée après le traitement
     * effectué pour construire la réponse) et pas null. null aurait indiqué de rester dans la même page (index.xhtml)
     * sans changer de vue.
     * Le fait de changer de vue va faire supprimer l'instance en cours du backing bean par CDI et donc on reprend
     * tout comme au début puisqu'une nouvelle instance du backing va être utilisée par la page index.xhtml.
     * @return "index"
     */
    public String nouveauChat() {
        return "index";
    }

    /**
     * Pour afficher la conversation dans le textArea de la page JSF.
     * La conversation contient l'historique des questions-réponses depuis le début.
     *
     * @param questionPosee la question qui vient de recevoir la réponse.
     */
    private void afficherConversation(String questionPosee) {
        this.conversation.append("== User:\n").append(questionPosee)
                .append("\n== Serveur:\n").append(reponse).append("\n");
    }

    public List<SelectItem> getRolesSysteme() {
        if (this.listeRolesSysteme == null) {
            // Génère les rôles de l'API prédéfinis
            this.listeRolesSysteme = new ArrayList<>();
            // Vous pouvez évidemment écrire ces rôles dans la langue que vous voulez.
            String role = """
                    You are a helpful assistant. You help the user to find the information they need.
                    If the user type a question, you answer it.
                    """;
            // 1er argument : la valeur du rôle (envoyé au serveur)
            // 2ème argument : le libellé du rôle dans la liste déroulante.
            this.listeRolesSysteme.add(new SelectItem(role, "Assistant"));

            role = """
                    You are an interpreter. You translate from English to French and from French to English.
                    If the user type a French text, you translate it into English.
                    If the user type an English text, you translate it into French.
                    If the text contains only one to three words, give some examples of usage of these words in English.
                    """;
            this.listeRolesSysteme.add(new SelectItem(role, "Traducteur Anglais-Français"));

            role = """
                    Your are a travel guide. If the user type the name of a country or of a town,
                    you tell them what are the main places to visit in the country or the town
                    are you tell them the average price of a meal.
                    """;
            this.listeRolesSysteme.add(new SelectItem(role, "Guide touristique"));
        }

        return this.listeRolesSysteme;
    }

}
