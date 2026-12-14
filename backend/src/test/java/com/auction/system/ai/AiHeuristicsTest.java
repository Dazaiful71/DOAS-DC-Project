package com.auction.system.ai;

import com.auction.system.domain.Category;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AiHeuristicsTest {
    @Test void parsesPriceCategoryAndKeywords() {
        Map<String, Object> f = new LinkedHashMap<>();
        AiService.parseHeuristic("sony headphones under 20k ending soon", f);
        assertThat(f.get("maxPrice")).isEqualTo(new BigDecimal("20000"));
        assertThat(f.get("category")).isEqualTo("ELECTRONICS");
        assertThat(f.get("endingWithinHours")).isEqualTo(24);
        assertThat((String) f.get("q")).contains("sony").contains("headphones");
    }

    @Test void lakhUnits() {
        Map<String, Object> f = new LinkedHashMap<>();
        AiService.parseHeuristic("omega watch above 1.5 lakh", f);
        assertThat((BigDecimal) f.get("minPrice")).isEqualByComparingTo("150000");
        assertThat(f.get("category")).isEqualTo("WATCHES");
    }

    @Test void guessesCategories() {
        assertThat(AiService.guessCategory("Canon EOS R6")).isEqualTo(Category.CAMERAS);
        assertThat(AiService.guessCategory("random widget")).isEqualTo(Category.OTHER);
    }

    @Test void roundsToFriendlyPrices() {
        assertThat(AiService.round(12_340)).isEqualByComparingTo("12500");
        assertThat(AiService.round(987)).isEqualByComparingTo("990");
        assertThat(AiService.round(0)).isNull();
    }

    @org.junit.jupiter.api.Test
    void anyOfBuildsSafeOrQuery() {
        org.assertj.core.api.Assertions.assertThat(AiService.anyOf("Sony WH-1000XM5 (Noise) Cancelling's; drop table"))
                .isEqualTo("sony | wh | 1000xm5 | noise | cancelling | drop | table");
        org.assertj.core.api.Assertions.assertThat(AiService.anyOf("!! ")).isEmpty();
    }

    @Test void agentAsksGeminiOnlyWhenWorthIt() {
        long now = 1_000_000_000L;
        assertThat(AgentService.worthAsking(null, 5, 86_400, now)).isTrue();                       // never asked
        var w = new AgentService.Waited(5, now);
        assertThat(AgentService.worthAsking(w, 5, 86_400, now + 10_000)).isFalse();                // nothing changed
        assertThat(AgentService.worthAsking(w, 6, 86_400, now + 10_000)).isTrue();                 // someone bid
        assertThat(AgentService.worthAsking(w, 5, 200, now + 10_000)).isTrue();                    // endgame
        assertThat(AgentService.worthAsking(w, 5, 86_400, now + AgentService.RECHECK_MS)).isTrue(); // periodic recheck
    }
}
