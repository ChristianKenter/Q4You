package app.service;

import app.dto.OllamaDTO;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.List;

public class OllamaService {

    private final ObjectMapper om = new ObjectMapper();

    public OllamaDTO ollamaAPI(String prompt)
            throws IOException, InterruptedException, URISyntaxException {

        String ollamaURI = "http://192.168.0.45:11434/api/generate";

        Map<String, Object> schema = Map.of(
            "type", "object",
            "properties", Map.of(
                "question", Map.of("type", "string"),
                "A", Map.of("type", "string"),
                "B", Map.of("type", "string"),
                "C", Map.of("type", "string"),
                "D", Map.of("type", "string"),
                "correct", Map.of(
                    "type", "string",
                    "enum", List.of("A", "B", "C", "D")
                )
            ),
            "required", List.of("question", "A", "B", "C", "D", "correct"),
            "additionalProperties", false
        );

        String topicPrompt = prompt.split("\\n", 2)[0];

        String structuredPrompt = topicPrompt +
            " Return a JSON object with question, A, B, C, D and correct." +
            " A through D contain four distinct answer options." +
            " Exactly one option must be factually correct." +
            " The correct field must contain its letter only." +
            " End the question with a question mark.";

        HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

        for (int attempt = 1; attempt <= 3; attempt++) {

            String json = om.writeValueAsString(Map.of(
                "model", "qwen2.5:3b",
                "prompt", structuredPrompt,
                "stream", false,
                "format", schema,
                "options", Map.of("temperature", 0.3)
            ));

            HttpRequest request = HttpRequest.newBuilder()
                .uri(new URI(ollamaURI))
                .timeout(Duration.ofSeconds(120))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();

            HttpResponse<String> response = client.send(
                request, HttpResponse.BodyHandlers.ofString()
            );

            if (response.statusCode() != 200) {
                throw new IOException(
                    "Ollama HTTP " + response.statusCode()
                    + ": " + response.body()
                );
            }

            try {
                JsonNode outer = om.readTree(response.body());
                JsonNode quiz = om.readTree(
                    outer.path("response").asText()
                );

                String question = quiz.path("question").asText().trim();
                String correct = quiz.path("correct").asText().trim();

                if (question.isBlank() ||
                    !List.of("A", "B", "C", "D").contains(correct)) {
                    throw new IllegalArgumentException("Invalid quiz");
                }

                if (!question.endsWith("?")) {
                    question += "?";
                }

                StringBuilder result = new StringBuilder(question);
                java.util.Set<String> seen = new java.util.HashSet<>();

                for (String letter : List.of("A", "B", "C", "D")) {
                    String option = quiz.path(letter).asText().trim();

                    if (option.isBlank() ||
                        !seen.add(option.toLowerCase(java.util.Locale.ROOT))) {
                        throw new IllegalArgumentException("Invalid options");
                    }

                    result.append("\n").append(letter)
                          .append(". ").append(option);
                }

                result.append("\nAnswer ")
                      .append(correct)
                      .append("... ")
                      .append(quiz.path(correct).asText().trim())
                      .append("...");

                OllamaDTO dto = new OllamaDTO();
                dto.setResponse(result.toString());

                return dto;
            } catch (Exception e) {
            }
        }

        throw new IOException("Ollama failed to generate a valid quiz after 3 attempts");
    }
}
