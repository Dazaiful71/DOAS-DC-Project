package com.auction.system.web;

import com.auction.system.ai.AgentService;
import com.auction.system.ai.AiService;
import com.auction.system.ai.GeminiClient;
import com.auction.system.domain.AgentStatus;
import com.auction.system.security.CurrentUser;
import com.auction.system.web.dto.Requests;
import com.auction.system.web.dto.Views;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class AiController {
    private final AiService ai;
    private final AgentService agents;
    private final GeminiClient gemini;

    @GetMapping("/api/ai/status")
    public Map<String, Object> status() { return gemini.status(); }

    @PostMapping("/api/ai/search")
    public Map<String, Object> search(@Valid @RequestBody Requests.AiSearch r) { return ai.search(r.query(), CurrentUser.get().orElse(null)); }

    @GetMapping("/api/ai/estimate/{auctionId}")
    public Map<String, Object> estimate(@PathVariable UUID auctionId) { return ai.estimateForAuction(auctionId); }

    @PostMapping("/api/ai/estimate")
    public Map<String, Object> estimateDraft(@Valid @RequestBody Requests.EstimateDraft r) {
        CurrentUser.require();
        return ai.estimateDraft(r.title(), r.category(), r.condition(), r.description());
    }

    @PostMapping(value = "/api/ai/listing", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> listing(@RequestPart(value = "image", required = false) MultipartFile image,
                                       @RequestPart(value = "hint", required = false) String hint) {
        CurrentUser.require();
        return ai.listingAssist(image, hint);
    }

    @GetMapping("/api/ai/recommendations")
    public Map<String, Object> recommendations() { return ai.recommendations(CurrentUser.require()); }

    @GetMapping("/api/agents")
    public List<Views.AgentView> myAgents() { return agents.mine(CurrentUser.require()); }

    @GetMapping("/api/agents/auction/{auctionId}")
    public Views.AgentView forAuction(@PathVariable UUID auctionId) { return agents.forAuction(CurrentUser.require(), auctionId); }

    @PostMapping("/api/agents/auction/{auctionId}")
    public Views.AgentView create(@PathVariable UUID auctionId, @Valid @RequestBody Requests.CreateAgent r) {
        return agents.create(CurrentUser.require(), auctionId, r.maxBudget(), r.strategy());
    }

    @PostMapping("/api/agents/{id}/{action}")
    public Views.AgentView control(@PathVariable UUID id, @PathVariable String action) {
        AgentStatus s = switch (action) {
            case "pause" -> AgentStatus.PAUSED;
            case "resume" -> AgentStatus.ACTIVE;
            case "stop" -> AgentStatus.STOPPED;
            default -> throw com.auction.system.common.ApiException.badRequest("BAD_ACTION", "Use pause, resume or stop");
        };
        return agents.setStatus(CurrentUser.require(), id, s);
    }
}
