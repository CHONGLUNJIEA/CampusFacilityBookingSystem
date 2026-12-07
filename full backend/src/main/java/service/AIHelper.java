package service;

import exception.AIServiceException;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.URI;
import java.time.LocalDateTime;

public class AIHelper {
    private static final int CONNECT_TIMEOUT_MILLIS = 5000;
    private static final int READ_TIMEOUT_MILLIS = 5000;

    private AIHelper() {
    }

    public static String ask(String prompt) throws AIServiceException {
        String actualPrompt = prompt == null ? "" : prompt;
        try {
            if (actualPrompt.trim().isEmpty()) {
                throw new AIServiceException("AI prompt must not be empty.");
            }

            AiConfiguration configuration = readConfiguration();
            String answer = sendRequest(configuration, actualPrompt);
            logInteraction(actualPrompt, answer);
            return answer;
        } catch (AIServiceException e) {
            try {
                logInteraction(actualPrompt, "FALLBACK: " + e.getMessage());
            } catch (AIServiceException loggingError) {
                e.addSuppressed(loggingError);
            }
            throw e;
        }
    }

    private static AiConfiguration readConfiguration() throws AIServiceException {
        String apiKey = null;
        String apiUrl = null;
        String model = null;

        try (BufferedReader reader = new BufferedReader(new FileReader("config.txt"))) {
            String line;
            while ((line = reader.readLine()) != null) {
                int separator = line.indexOf('=');
                if (separator < 0) {
                    continue;
                }
                String key = line.substring(0, separator).trim();
                String value = line.substring(separator + 1).trim();
                if ("API_KEY".equals(key)) {
                    apiKey = value;
                } else if ("API_URL".equals(key)) {
                    apiUrl = value;
                } else if ("MODEL".equals(key)) {
                    model = value;
                }
            }
        } catch (IOException e) {
            // config.txt is optional: environment variables can supply the
            // AI configuration instead (useful for cloud deployments).
        }

        if (apiKey == null || apiKey.isEmpty()) {
            apiKey = System.getenv("API_KEY");
        }
        if (apiUrl == null || apiUrl.isEmpty()) {
            apiUrl = System.getenv("API_URL");
        }
        if (model == null || model.isEmpty()) {
            model = System.getenv("MODEL");
        }

        if (apiKey == null || apiKey.isEmpty()
                || apiUrl == null || apiUrl.isEmpty()
                || model == null || model.isEmpty()) {
            throw new AIServiceException(
                    "config.txt (or API_KEY, API_URL, MODEL environment variables) "
                            + "must define non-empty values.");
        }

        try {
            URI endpoint = URI.create(apiUrl);
            String protocol = endpoint.getScheme();
            if (!endpoint.isAbsolute() || endpoint.getHost() == null
                    || (!"http".equalsIgnoreCase(protocol)
                    && !"https".equalsIgnoreCase(protocol))) {
                throw new AIServiceException("API_URL must use HTTP or HTTPS.");
            }
        } catch (IllegalArgumentException e) {
            throw new AIServiceException("API_URL is invalid.", e);
        }

        return new AiConfiguration(apiKey, apiUrl, model);
    }

    private static String sendRequest(AiConfiguration configuration, String prompt)
            throws AIServiceException {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) URI.create(configuration.apiUrl)
                    .toURL().openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(CONNECT_TIMEOUT_MILLIS);
            connection.setReadTimeout(READ_TIMEOUT_MILLIS);
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty(
                    "Authorization", "Bearer " + configuration.apiKey);
            connection.setDoOutput(true);

            String payload = "{\"model\":\"" + escapeJson(configuration.model)
                    + "\",\"messages\":[{\"role\":\"user\",\"content\":\""
                    + escapeJson(prompt) + "\"}]}";
            try (OutputStreamWriter writer =
                         new OutputStreamWriter(connection.getOutputStream(), "UTF-8")) {
                writer.write(payload);
            }

            int statusCode = connection.getResponseCode();
            if (statusCode != HttpURLConnection.HTTP_OK) {
                throw new AIServiceException(
                        "AI service returned HTTP status " + statusCode + ".");
            }

            String response = readResponse(connection);
            if (response.trim().isEmpty()) {
                throw new AIServiceException("AI service returned an empty response.");
            }
            String content = extractContent(response);
            if (content.trim().isEmpty()) {
                throw new AIServiceException("AI service returned empty content.");
            }
            return content;
        } catch (AIServiceException e) {
            throw e;
        } catch (IOException e) {
            throw new AIServiceException(
                    "AI service request failed or timed out.", e);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String readResponse(HttpURLConnection connection)
            throws IOException {
        StringBuilder response = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(connection.getInputStream(), "UTF-8"))) {
            char[] buffer = new char[2048];
            int charactersRead;
            while ((charactersRead = reader.read(buffer)) != -1) {
                response.append(buffer, 0, charactersRead);
            }
        }
        return response.toString();
    }

    private static String extractContent(String response) throws AIServiceException {
        int contentKey = response.indexOf("\"content\"");
        if (contentKey < 0) {
            throw new AIServiceException(
                    "AI response does not contain a content field.");
        }

        int colon = response.indexOf(':', contentKey + 9);
        if (colon < 0) {
            throw new AIServiceException("AI response content field is malformed.");
        }
        int openingQuote = colon + 1;
        while (openingQuote < response.length()
                && Character.isWhitespace(response.charAt(openingQuote))) {
            openingQuote++;
        }
        if (openingQuote >= response.length() || response.charAt(openingQuote) != '"') {
            throw new AIServiceException("AI response content is not a string.");
        }

        StringBuilder encodedContent = new StringBuilder();
        boolean escaped = false;
        int position = openingQuote + 1;
        boolean foundEndQuote = false;
        while (position < response.length()) {
            char character = response.charAt(position++);
            if (escaped) {
                encodedContent.append('\\').append(character);
                escaped = false;
            } else if (character == '\\') {
                escaped = true;
            } else if (character == '"') {
                foundEndQuote = true;
                break;
            } else {
                encodedContent.append(character);
            }
        }
        if (!foundEndQuote || escaped) {
            throw new AIServiceException("AI response content string is unterminated.");
        }
        return unescapeJson(encodedContent.toString());
    }

    private static String unescapeJson(String value) throws AIServiceException {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            if (character != '\\') {
                result.append(character);
                continue;
            }
            if (++i >= value.length()) {
                throw new AIServiceException("Incomplete escape in AI response content.");
            }

            char escaped = value.charAt(i);
            switch (escaped) {
                case '"':
                case '\\':
                case '/':
                    result.append(escaped);
                    break;
                case 'n':
                    result.append('\n');
                    break;
                case 'r':
                    result.append('\r');
                    break;
                case 't':
                    result.append('\t');
                    break;
                case 'b':
                    result.append('\b');
                    break;
                case 'f':
                    result.append('\f');
                    break;
                case 'u':
                    if (i + 4 >= value.length()) {
                        throw new AIServiceException(
                                "Incomplete Unicode escape in AI response content.");
                    }
                    int codeUnit = 0;
                    for (int digitIndex = 0; digitIndex < 4; digitIndex++) {
                        int digit = Character.digit(value.charAt(++i), 16);
                        if (digit < 0) {
                            throw new AIServiceException(
                                    "Invalid Unicode escape in AI response content.");
                        }
                        codeUnit = (codeUnit << 4) | digit;
                    }
                    result.append((char) codeUnit);
                    break;
                default:
                    throw new AIServiceException(
                            "Invalid escape in AI response content.");
            }
        }
        return result.toString();
    }

    private static String escapeJson(String value) {
        StringBuilder escaped = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            switch (character) {
                case '"':
                    escaped.append("\\\"");
                    break;
                case '\\':
                    escaped.append("\\\\");
                    break;
                case '\n':
                    escaped.append("\\n");
                    break;
                case '\r':
                    escaped.append("\\r");
                    break;
                case '\t':
                    escaped.append("\\t");
                    break;
                case '\b':
                    escaped.append("\\b");
                    break;
                case '\f':
                    escaped.append("\\f");
                    break;
                default:
                    if (character < 0x20) {
                        escaped.append("\\u");
                        String hex = Integer.toHexString(character);
                        for (int padding = hex.length(); padding < 4; padding++) {
                            escaped.append('0');
                        }
                        escaped.append(hex);
                    } else {
                        escaped.append(character);
                    }
            }
        }
        return escaped.toString();
    }

    private static void logInteraction(String prompt, String response)
            throws AIServiceException {
        try (BufferedWriter writer =
                     new BufferedWriter(new FileWriter("ai_log.txt", true))) {
            writer.write("[" + LocalDateTime.now() + "]");
            writer.newLine();
            writer.write("PROMPT: " + prompt);
            writer.newLine();
            writer.write("RESPONSE: " + response);
            writer.newLine();
            writer.write("----------------------------------------");
            writer.newLine();
        } catch (IOException e) {
            throw new AIServiceException("Unable to append to ai_log.txt.", e);
        }
    }

    private static final class AiConfiguration {
        private final String apiKey;
        private final String apiUrl;
        private final String model;

        private AiConfiguration(String apiKey, String apiUrl, String model) {
            this.apiKey = apiKey;
            this.apiUrl = apiUrl;
            this.model = model;
        }
    }
}
