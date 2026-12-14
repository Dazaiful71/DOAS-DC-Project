package com.auction.system.web.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

/** Request bodies with validation. Identity always comes from the JWT, never from these. */
public final class Requests {
    private Requests() {}

    public record Register(
            @NotBlank @Pattern(regexp = "^[a-zA-Z0-9_.]{3,24}$", message = "3-24 letters, numbers, _ or .") String username,
            @NotBlank @Email @Size(max = 120) String email,
            @NotBlank @Size(min = 8, max = 72, message = "must be 8-72 characters") String password,
            @Size(max = 80) String displayName) {}

    public record Login(@NotBlank String login, @NotBlank String password) {}

    public record UpdateProfile(@Size(max = 80) String displayName, @Size(max = 500) String bio,
                                @Size(max = 80) String location, @Size(max = 500) String avatarUrl) {}

    public record CreateAuction(
            @NotBlank @Size(min = 4, max = 140) String title,
            @NotBlank @Size(min = 10, max = 5000) String description,
            @NotBlank String category,
            String condition,
            @NotNull @DecimalMin("1.00") @DecimalMax("100000000") BigDecimal startingPrice,
            @DecimalMin("1.00") BigDecimal reservePrice,
            @DecimalMin("1.00") BigDecimal buyNowPrice,
            @DecimalMin("1.00") BigDecimal minIncrement,
            @Min(1) @Max(720) Integer durationHours,
            @Size(max = 8) List<@Size(max = 500) String> imageUrls,
            @Size(max = 12) List<@Size(max = 30) String> tags) {}

    public record UpdateAuction(
            @Size(min = 4, max = 140) String title,
            @Size(min = 10, max = 5000) String description,
            String category,
            String condition,
            @DecimalMin("1.00") BigDecimal startingPrice,
            @DecimalMin("1.00") BigDecimal reservePrice,
            @DecimalMin("1.00") BigDecimal buyNowPrice,
            @Size(max = 8) List<@Size(max = 500) String> imageUrls,
            @Size(max = 12) List<@Size(max = 30) String> tags) {}

    public record PlaceBid(@NotNull @DecimalMin("1.00") BigDecimal amount, @DecimalMin("1.00") BigDecimal maxAmount) {}

    public record Amount(@NotNull @DecimalMin("1.00") @DecimalMax("500000") BigDecimal amount) {}

    public record Ship(@Size(max = 120) String tracking) {}

    public record Dispute(@NotBlank @Size(max = 500) String reason) {}

    public record Rate(@Min(1) @Max(5) int stars, @Size(max = 500) String comment) {}

    public record Resolve(@NotBlank @Pattern(regexp = "REFUND|RELEASE") String outcome, @Size(max = 500) String note) {}

    public record CreateAgent(@NotNull @DecimalMin("1.00") BigDecimal maxBudget,
                              @NotBlank @Size(max = 600) String strategy) {}

    public record AiSearch(@NotBlank @Size(max = 300) String query) {}

    public record EstimateDraft(@NotBlank @Size(max = 140) String title, String category, String condition,
                                @Size(max = 2000) String description) {}

    public record Copilot(@NotBlank @Size(max = 1000) String question) {}

    public record RoleChange(@NotBlank @Pattern(regexp = "USER|ADMIN") String role) {}

    public record Moderate(@NotBlank @Pattern(regexp = "APPROVE|REJECT") String decision, @Size(max = 500) String note) {}

    public record Election(@Pattern(regexp = "BULLY|RING") String algorithm) {}

    public record FailNode(@Min(5) @Max(300) int seconds) {}
}
