package co.vidacruz.asistente.llm;

import java.util.stream.Collectors;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;

import reactor.core.publisher.Mono;

/**
 * Adaptador Spring AI. Usa la API de streaming (WebClient, no bloqueante) y concatena los tokens;
 * asi la llamada al LLM nunca ocupa un hilo del event loop.
 */
public class SpringAiLlmClient implements LlmClient {

    private final ChatClient chatClient;

    public SpringAiLlmClient(ChatModel chatModel) {
        this.chatClient = ChatClient.create(chatModel);
    }

    @Override
    public Mono<String> completar(String instruccionesSistema, String mensajeUsuario) {
        return chatClient.prompt()
                .system(instruccionesSistema)
                .user(mensajeUsuario)
                .stream()
                .content()
                .collect(Collectors.joining());
    }
}
