package org.example.slackagent;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

@Component
public class LokiClient {

    private final HttpClient httpClient = HttpClient.newHttpClient();
    private final String baseUrl;

    public LokiClient(@Value("${loki.url}") String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public List<String> queryLogs(String logQl, int limit) throws IOException {
        String url = baseUrl + "/loki/api/v1/query_range?query="
                + URLEncoder.encode(logQl, StandardCharsets.UTF_8)
                + "&limit=" + limit;
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).GET().build();

        HttpResponse<String> response;
        try {
            response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while querying Loki", e);
        }

        if (response.statusCode() != 200) {
            throw new IOException("Loki returned status " + response.statusCode());
        }

        JsonObject root = JsonParser.parseString(response.body()).getAsJsonObject();
        List<String> lines = new ArrayList<>();
        for (JsonElement stream : root.getAsJsonObject("data").getAsJsonArray("result")) {
            for (JsonElement entry : stream.getAsJsonObject().getAsJsonArray("values")) {
                lines.add(entry.getAsJsonArray().get(1).getAsString());
            }
        }
        return lines;
    }

    public List<String> searchLogs(String text, int limit) throws IOException {
        String escaped = text.replace("\\", "\\\\").replace("\"", "\\\"");
        return queryLogs("{app=\"demo\"} |= \"" + escaped + "\"", limit);
    }

}