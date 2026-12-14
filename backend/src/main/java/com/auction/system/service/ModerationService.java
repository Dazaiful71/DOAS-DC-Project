package com.auction.system.service;

import com.auction.system.ai.GeminiClient;
import com.auction.system.ai.AiSchemas;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Screens new listings. A keyword screen always runs; Gemini adds a policy check that catches what
 * keywords miss (counterfeits described indirectly, scams, off-platform payment requests).
 */
@Service
@RequiredArgsConstructor
public class ModerationService {
    public record Verdict(boolean flagged, String reason, String source) {}

    private static final List<Pattern> BLOCK = List.of(
            Pattern.compile("\\b(replica|counterfeit|fake|knock[- ]?off|1:1 copy|super ?copy|aaa ?quality)\\b"),
            Pattern.compile("\\b(gun|firearm|ammo|ammunition|pistol|rifle|explosive)s?\\b"),
            Pattern.compile("\\b(cocaine|heroin|mdma|meth|weed|marijuana|ganja)\\b"),
            Pattern.compile("\\b(whats ?app|telegram|upi|gpay|paytm|bank transfer|pay outside|direct payment|dm me)\\b"),
            Pattern.compile("\\b(ivory|rhino horn|pangolin)\\b"),
            Pattern.compile("\\b(stolen|no questions asked)\\b"));

    private final GeminiClient gemini;

    public Verdict review(String title, String description, String category) {
        String text = (title + " " + description).toLowerCase(Locale.ROOT);
        for (Pattern p : BLOCK) {
            var m = p.matcher(text);
            if (m.find()) return new Verdict(true, "Mentions \"" + m.group() + "\", which our listing policy restricts", "rules");
        }
        if (!gemini.enabled()) return new Verdict(false, null, "rules");
        return gemini.json(
                        "You moderate listings for an online auction marketplace in India. Flag only clear policy problems: " +
                        "counterfeits or replicas, weapons, drugs, wildlife products, stolen goods, adult content, hate, " +
                        "requests to pay or chat off-platform, or obvious scams. Ordinary used goods are fine. Be concise.",
                        List.of(gemini.text("Category: " + category + "\nTitle: " + title + "\nDescription: " + description)),
                        AiSchemas.MODERATION, 0.0)
                .map((JsonNode j) -> j.path("flagged").asBoolean(false)
                        ? new Verdict(true, j.path("reason").asText("Held for policy review"), "gemini")
                        : new Verdict(false, null, "gemini"))
                .orElse(new Verdict(false, null, "rules"));
    }
}
