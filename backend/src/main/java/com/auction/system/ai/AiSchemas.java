package com.auction.system.ai;

import com.auction.system.domain.Category;
import com.auction.system.domain.ItemCondition;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Arrays;
import java.util.List;

import static com.auction.system.ai.Schemas.array;
import static com.auction.system.ai.Schemas.bool;
import static com.auction.system.ai.Schemas.enumOf;
import static com.auction.system.ai.Schemas.integer;
import static com.auction.system.ai.Schemas.num;
import static com.auction.system.ai.Schemas.obj;
import static com.auction.system.ai.Schemas.str;

/** Response schemas for every structured Gemini call. */
public final class AiSchemas {
    private AiSchemas() {}

    static final List<String> CATEGORIES = Arrays.stream(Category.values()).map(Enum::name).toList();
    static final List<String> CONDITIONS = Arrays.stream(ItemCondition.values()).map(Enum::name).toList();

    public static final ObjectNode MODERATION = obj(
            "flagged", bool("true only for a clear policy violation"),
            "reason", str("one short sentence for the seller; empty if not flagged"));

    public static final ObjectNode LISTING = obj(
            "title", str("catchy but accurate listing title, max 90 chars, include brand/model if visible"),
            "description", str("3-5 sentence description: what it is, notable features, visible condition; no invented facts"),
            "category", enumOf("best category", CATEGORIES),
            "condition", enumOf("visible condition", CONDITIONS),
            "tags", array(str("lowercase keyword"), "4-8 search tags"),
            "highlights", array(str("short bullet"), "2-4 selling points"),
            "suggestedStartingPrice", num("sensible starting bid in INR"),
            "estimatedValue", num("likely final price in INR"),
            "confidence", num("0-1 confidence in the identification"));

    public static final ObjectNode ESTIMATE = obj(
            "low", num("low end of the likely final price, INR"),
            "high", num("high end of the likely final price, INR"),
            "suggested", num("single best estimate, INR"),
            "confidence", num("0-1"),
            "rationale", str("2-3 sentences explaining the range, citing comparable sales when given"),
            "tips", array(str("short tip"), "1-3 tips for the bidder or seller"));

    public static final ObjectNode SEARCH = obj(
            "?q", str("free-text keywords to match, without price or category words"),
            "?category", enumOf("category if the user implied one", CATEGORIES),
            "?minPrice", num("minimum current price in INR"),
            "?maxPrice", num("maximum current price in INR"),
            "?condition", enumOf("condition if specified", CONDITIONS),
            "?endingWithinHours", integer("if the user wants items ending soon"),
            "sort", enumOf("ordering", List.of("ending", "newest", "price_asc", "price_desc", "popular")),
            "explanation", str("one short sentence restating how the query was understood"));

    public static final ObjectNode FRAUD = obj(
            "summary", str("2-3 sentence plain-English assessment for a trust & safety admin"),
            "riskLevel", enumOf("overall risk", List.of("LOW", "MEDIUM", "HIGH")),
            "recommendedAction", str("one concrete next step"));

    public static final ObjectNode RECOMMEND = obj(
            "picks", array(obj("id", str("auction id from the list"), "reason", str("max 12 words, why it fits this user")),
                    "up to 8 best matches in order"));
}
