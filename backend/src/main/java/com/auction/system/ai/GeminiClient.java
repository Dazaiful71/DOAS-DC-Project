package com.auction.system.ai;

import com.auction.system.config.AppProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiFunction;

/**
 * Minimal Gemini REST client (generateContent): structured JSON output, image input and a
 * function-calling loop. Every caller has a non-AI fallback, so a missing key or an outage never
 * breaks a feature, it only makes it less clever.
 */
@Slf4j
@Component
public class GeminiClient {
    private static final String BASE = "https://generativelanguage.googleapis.com/v1beta/models/";

    private final ObjectMapper mapper;
    private final String apiKey;
    private final String model;
    private final String fastModel;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    private final AtomicLong calls = new AtomicLong();
    private final AtomicLong failures = new AtomicLong();
    private final AtomicLong totalLatency = new AtomicLong();
    private volatile String lastError;
    private volatile String lastModelVersion;

    public GeminiClient(AppProperties props, ObjectMapper mapper) {
        this.mapper = mapper;
        this.apiKey = props.ai().googleApiKey() == null ? "" : props.ai().googleApiKey().trim();
        this.model = blankTo(props.ai().geminiModel(), "gemini-3.5-flash");
        this.fastModel = blankTo(props.ai().geminiFastModel(), "gemini-3.5-flash-lite");
    }

    private static String blankTo(String v, String dflt) { return v == null || v.isBlank() ? dflt : v.trim(); }

    public boolean enabled() { return !apiKey.isEmpty(); }

    public String model() { return model; }

    public Map<String, Object> status() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("provider", "Google Gemini");
        m.put("enabled", enabled());
        m.put("model", model);
        m.put("fastModel", fastModel);
        m.put("calls", calls.get());
        m.put("failures", failures.get());
        long ok = calls.get() - failures.get();
        m.put("avgLatencyMs", ok <= 0 ? 0 : totalLatency.get() / Math.max(1, ok));
        m.put("lastModelVersion", lastModelVersion);
        m.put("lastError", lastError);
        return m;
    }

    // ------------------------------------------------------------------ parts

    public ObjectNode text(String t) { return mapper.createObjectNode().put("text", t); }

    public ObjectNode image(String mime, byte[] bytes) {
        ObjectNode p = mapper.createObjectNode();
        p.putObject("inline_data").put("mime_type", mime).put("data", Base64.getEncoder().encodeToString(bytes));
        return p;
    }

    public ObjectMapper mapper() { return mapper; }

    // ------------------------------------------------------------------ structured output

    /** One request whose answer must match the given OpenAPI-style schema. Empty on any failure. */
    public Optional<JsonNode> json(String system, List<ObjectNode> parts, JsonNode schema, double temperature) {
        return json(system, parts, schema, temperature, true);
    }

    /** fast = the low-latency model for interactive features; otherwise the stronger model. */
    public Optional<JsonNode> json(String system, List<ObjectNode> parts, JsonNode schema, double temperature, boolean fast) {
        if (!enabled()) return Optional.empty();
        ObjectNode body = mapper.createObjectNode();
        if (system != null) body.putObject("systemInstruction").putArray("parts").add(text(system));
        ObjectNode user = body.putArray("contents").addObject();
        user.put("role", "user");
        ArrayNode ps = user.putArray("parts");
        parts.forEach(ps::add);
        ObjectNode gen = body.putObject("generationConfig");
        gen.put("temperature", temperature);
        gen.put("responseMimeType", "application/json");
        gen.set("responseSchema", schema);
        return callWithFallback(body, fast).flatMap(resp -> {
            String txt = firstText(resp);
            if (txt == null) return Optional.empty();
            try {
                return Optional.of(mapper.readTree(stripFences(txt)));
            } catch (Exception e) {
                fail("unparseable JSON from model");
                return Optional.empty();
            }
        });
    }

    // ------------------------------------------------------------------ function calling

    public record ToolCall(String name, JsonNode args, JsonNode result) {}

    public record AgentRun(String text, List<ToolCall> calls) {}

    /**
     * Runs the model with tools until it answers in text (or maxSteps is hit). The model's own content,
     * including thought signatures, is echoed back verbatim each turn as the API requires.
     */
    public Optional<AgentRun> runTools(String system, String prompt, ArrayNode functionDeclarations,
                                       BiFunction<String, JsonNode, JsonNode> handler, int maxSteps) {
        return runTools(system, prompt, functionDeclarations, handler, maxSteps, false);
    }

    public Optional<AgentRun> runTools(String system, String prompt, ArrayNode functionDeclarations,
                                       BiFunction<String, JsonNode, JsonNode> handler, int maxSteps, boolean fast) {
        if (!enabled()) return Optional.empty();
        ArrayNode contents = mapper.createArrayNode();
        ObjectNode first = contents.addObject();
        first.put("role", "user");
        first.putArray("parts").add(text(prompt));
        List<ToolCall> trace = new ArrayList<>();
        for (int step = 0; step < maxSteps; step++) {
            ObjectNode body = mapper.createObjectNode();
            if (system != null) body.putObject("systemInstruction").putArray("parts").add(text(system));
            body.set("contents", contents);
            body.putArray("tools").addObject().set("functionDeclarations", functionDeclarations);
            ObjectNode gen = body.putObject("generationConfig");
            gen.put("temperature", 0.2);
            Optional<JsonNode> resp;
            if (fast) {
                resp = call(fastModel, body, 20);
            } else {
                gen.putObject("thinkingConfig").put("thinkingLevel", "low");
                resp = call(model, body, 60);
            }
            if (resp.isEmpty()) return trace.isEmpty() ? Optional.empty() : Optional.of(new AgentRun(null, trace));
            JsonNode content = resp.get().path("candidates").path(0).path("content");
            if (content.isMissingNode()) return Optional.of(new AgentRun(firstText(resp.get()), trace));
            contents.add(content);

            List<JsonNode> fcs = new ArrayList<>();
            StringBuilder text = new StringBuilder();
            for (JsonNode p : content.path("parts")) {
                if (p.has("functionCall")) fcs.add(p.get("functionCall"));
                else if (p.has("text") && !p.path("thought").asBoolean(false)) text.append(p.get("text").asText());
            }
            if (fcs.isEmpty()) return Optional.of(new AgentRun(text.toString().trim(), trace));

            ObjectNode reply = mapper.createObjectNode();
            reply.put("role", "user");
            ArrayNode replyParts = reply.putArray("parts");
            for (JsonNode fc : fcs) {
                String name = fc.path("name").asText();
                JsonNode args = fc.path("args");
                JsonNode result;
                try {
                    result = handler.apply(name, args);
                } catch (Exception e) {
                    result = mapper.createObjectNode().put("error", e.getMessage());
                }
                trace.add(new ToolCall(name, args, result));
                ObjectNode fr = replyParts.addObject().putObject("functionResponse");
                fr.put("name", name);
                if (fc.has("id")) fr.put("id", fc.get("id").asText());
                fr.putObject("response").set("result", result);
            }
            contents.add(reply);
        }
        return Optional.of(new AgentRun(null, trace));
    }

    // ------------------------------------------------------------------ transport

    /** Tries the preferred model, then the other one (covers 503 "high demand" and timeouts). */
    private Optional<JsonNode> callWithFallback(ObjectNode body, boolean fast) {
        Optional<JsonNode> r = fast ? call(fastModel, body, 15) : call(model, withThinking(body), 45);
        if (r.isPresent()) return r;
        return fast ? call(model, withThinking(body), 30) : call(fastModel, body, 15);
    }

    private ObjectNode withThinking(ObjectNode body) {
        ObjectNode copy = body.deepCopy();
        ((ObjectNode) copy.get("generationConfig")).putObject("thinkingConfig").put("thinkingLevel", "low");
        return copy;
    }

    private Optional<JsonNode> call(String modelName, ObjectNode body, int timeoutSeconds) {
        calls.incrementAndGet();
        long t0 = System.currentTimeMillis();
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(BASE + modelName + ":generateContent"))
                    .timeout(Duration.ofSeconds(timeoutSeconds))
                    .header("Content-Type", "application/json")
                    .header("x-goog-api-key", apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)))
                    .build();
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() == 503 || resp.statusCode() == 429) {
                // Capacity spikes on Google's side are usually gone within a second; one quick retry saves a fallback.
                Thread.sleep(700);
                resp = http.send(req, HttpResponse.BodyHandlers.ofString());
            }
            if (resp.statusCode() / 100 != 2) {
                JsonNode err = safeRead(resp.body());
                fail("HTTP " + resp.statusCode() + ": " + err.path("error").path("message").asText(resp.body().length() > 200 ? resp.body().substring(0, 200) : resp.body()));
                return Optional.empty();
            }
            totalLatency.addAndGet(System.currentTimeMillis() - t0);
            JsonNode json = mapper.readTree(resp.body());
            lastModelVersion = json.path("modelVersion").asText(modelName);
            String block = json.path("promptFeedback").path("blockReason").asText("");
            if (!block.isEmpty()) {
                fail("blocked: " + block);
                return Optional.empty();
            }
            return Optional.of(json);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            fail("interrupted");
            return Optional.empty();
        } catch (Exception e) {
            fail(e.getClass().getSimpleName() + ": " + e.getMessage());
            return Optional.empty();
        }
    }

    private JsonNode safeRead(String s) {
        try { return mapper.readTree(s); } catch (Exception e) { return mapper.createObjectNode(); }
    }

    private void fail(String msg) {
        failures.incrementAndGet();
        lastError = msg;
        log.warn("Gemini call failed: {}", msg);
    }

    private static String firstText(JsonNode resp) {
        StringBuilder sb = new StringBuilder();
        for (JsonNode p : resp.path("candidates").path(0).path("content").path("parts")) {
            if (p.has("text") && !p.path("thought").asBoolean(false)) sb.append(p.get("text").asText());
        }
        return sb.isEmpty() ? null : sb.toString();
    }

    private static String stripFences(String s) {
        String t = s.trim();
        if (t.startsWith("```")) {
            t = t.replaceFirst("^```(json)?", "");
            int end = t.lastIndexOf("```");
            if (end >= 0) t = t.substring(0, end);
        }
        return t.trim();
    }
}
